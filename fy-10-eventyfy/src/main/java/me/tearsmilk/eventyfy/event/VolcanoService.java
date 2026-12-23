package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.api.VolcanoEndEvent;
import me.tearsmilk.eventyfy.api.VolcanoPhaseEvent;
import me.tearsmilk.eventyfy.api.VolcanoStartEvent;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.terrain.Mountain;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import me.tearsmilk.eventyfy.util.Params;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Runs the events, one at a time. Phases change on the global thread only; blocks and entities belong to the region of the place. */
public final class VolcanoService {

    public enum Answer { ACCEPTED, /** Another volcano is active. */ BUSY, /** No kind, no world or no point to look at. */ IMPOSSIBLE }

    /** How long a phase without its own clock may take before somebody has to know. */
    private static final long STUCK = 5 * 60_000L;

    private final EventyFyPlugin plugin;
    private final PlaceFinder finder;
    private final Guide guide;
    private volatile Volcano current;
    private volatile boolean closed;

    public VolcanoService(EventyFyPlugin plugin) {
        this.plugin = plugin;
        this.finder = new PlaceFinder(plugin);
        this.guide = new Guide(plugin);
    }

    private FileConfiguration config() {
        return plugin.getConfig();
    }

    /** The active volcano, the search included, or null. Any thread. */
    public Volcano current() {
        return current;
    }

    public Guide guide() {
        return guide;
    }

    /** Whether a new volcano may be asked for now. */
    public boolean ready() {
        return current == null && !closed;
    }

    // ---- starting --------------------------------------------------------------------

    /** Any thread. With ACCEPTED the request gets exactly one started() or failed() later, otherwise nothing. */
    public Answer start(Request request) {
        Volcano v;
        synchronized (this) {
            if (closed || current != null) {
                return Answer.BUSY;
            }
            VolcanoKind kind = request.kind != null ? request.kind : random(request);
            if (kind == null || request.at == null && !finder.possible()) {
                return Answer.IMPOSSIBLE;
            }
            v = new Volcano(kind, request);
            current = v;
        }
        plugin.sched().global(() -> finder.find(v.kind, request, () -> v.phase() == Phase.SEARCHING && current == v, (p, spec) -> found(v, p, spec)));
        return Answer.ACCEPTED;
    }

    private VolcanoKind random(Request request) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (request.event != null) {
            return plugin.kinds().random(request.event, random);
        }
        VolcanoKind kind = plugin.kinds().random(plugin.cycle().today(), random);
        // somebody who asks for any event gets one also out of season
        return kind != null || request.source == Request.Source.SCHEDULE ? kind : plugin.kinds().random((LocalDate) null, random);
    }

    private void found(Volcano v, Place p, TerrainSpec spec) {
        if (current != v || v.phase() != Phase.SEARCHING) {
            if (p != null) {
                finder.release(p);
            }
            return;
        }
        if (p == null) {
            cancel(v, "no-place");
            return;
        }
        v.place(p);
        v.spec = spec;
        VolcanoStartEvent event = new VolcanoStartEvent(v);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            cancel(v, "cancelled");
            return;
        }
        plugin.getLogger().info(v.kind.event.title() + " " + v.kind.id + " (" + v.id + ") is coming to " + p.world.getName() + " " + p.x + " " + p.y + " " + p.z
                + " (radius " + p.radius + ", height " + spec.height() + ", places checked: " + p.attempts + ")");
        v.request.placed(v);
        enter(v, Phase.SEARCHING, Phase.COUNTDOWN);
        if (!v.request.byName.isEmpty()) {
            guide.broadcast(v, "announce.summoned");
        }
    }

    int seconds(Volcano v, Phase phase) {
        Integer own = v.kind.phases.get(phase.key());
        return Math.max(1, own != null ? own : config().getInt("phases." + phase.key()));
    }

    /** Move on, start the clock, tell everybody. Global thread. */
    private boolean enter(Volcano v, Phase from, Phase to) {
        if (!v.move(from, to)) {
            return false;
        }
        if (to != Phase.GROWTH && to != Phase.SINKING) {
            v.phaseEnds = System.currentTimeMillis() + seconds(v, to) * 1000L;
        }
        Bukkit.getPluginManager().callEvent(new VolcanoPhaseEvent(v, from, to));
        guide.announce(v, to);
        return true;
    }

    // ---- the clock -------------------------------------------------------------------

    /** Every second on the global thread. */
    public void tick() {
        Volcano v = current;
        if (v == null) {
            return;
        }
        if (v.place() != null && Bukkit.getWorld(v.place().world.getUID()) == null) {
            lost(v);
            return;
        }
        Phase phase = v.phase();
        long now = System.currentTimeMillis();
        boolean due = v.phaseEnds != 0 && now >= v.phaseEnds;
        switch (phase) {
            case SEARCHING:
                if (now - v.phaseBegan > 10 * 60_000L) {
                    plugin.getLogger().warning("The search of a place got stuck");
                    cancel(v, "no-place");
                }
                break;
            case COUNTDOWN:
                if (due) {
                    if (enter(v, Phase.COUNTDOWN, Phase.TREMOR)) {
                        prepare(v);
                    }
                } else if (config().getIntegerList("announce.countdown-at").contains(v.secondsLeft())) {
                    guide.broadcast(v, "announce.countdown");
                    guide.sound(v, "sounds.countdown");
                }
                break;
            case TREMOR:
                if (due && v.mountain() != null) {
                    grow(v);
                } else if (now - v.phaseBegan > seconds(v, Phase.TREMOR) * 1000L + STUCK) {
                    plugin.getLogger().warning(v.kind.event.title() + " " + v.id + ": the mountain was not planned in time");
                    cancel(v, "error");
                }
                break;
            case GROWTH:
                if (now - v.phaseBegan > seconds(v, Phase.GROWTH) * 3000L + STUCK) {
                    plugin.getLogger().warning(v.kind.event.title() + " " + v.id + ": the mountain does not grow, the land is put back");
                    sink(v, true);
                }
                break;
            case RUMBLE:
                if (due && enter(v, Phase.RUMBLE, Phase.ERUPTION)) {
                    region(v, () -> v.kind.play.start(v, seconds(v, Phase.ERUPTION) * 20));
                }
                break;
            case ERUPTION:
                if (due && enter(v, Phase.ERUPTION, Phase.COOLING)) {
                    region(v, () -> v.kind.play.cooling(v, seconds(v, Phase.COOLING) * 20));
                }
                break;
            case COOLING:
                if (due || now - v.phaseBegan > 3000 && v.kind.play.finished(v)) {
                    sink(v, false);
                }
                break;
            case SINKING:
                if (now - v.phaseBegan > seconds(v, Phase.SINKING) * 3000L + STUCK) {
                    plugin.getLogger().severe(v.kind.event.title() + " " + v.id + " did not sink in time, the rest of the land is put back at the next start");
                    over(v, true);
                }
                break;
            default:
        }
        if (v.place() != null && current == v) {
            v.kind.play.second(v);
            guide.tick(v);
        }
    }

    /** On the thread that owns the place; an error there ends the event instead of leaving it hanging. */
    private void region(Volcano v, Runnable task) {
        plugin.sched().regionLater(v.place().at(0), () -> {
            try {
                task.run();
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + " in phase " + v.phase().key(), e);
                plugin.sched().global(() -> {
                    if (v.mountain() != null) {
                        sink(v, true);
                    } else {
                        cancel(v, "error");
                    }
                });
            }
        }, 1L);
    }

    private void prepare(Volcano v) {
        v.preparing = true;
        try {
            plugin.mountains().prepare(v, v.spec, ThreadLocalRandom.current().nextLong(), m -> planned(v, m), reason -> {
                v.preparing = false;
                if (v.phase() == Phase.TREMOR) {
                    plugin.getLogger().info(v.kind.event.title() + " " + v.id + " is called off: " + reason);
                    cancel(v, reason);
                } else {
                    over(v, true); // stopped in the meantime
                }
            });
        } catch (RuntimeException | LinkageError e) {
            v.preparing = false;
            plugin.trouble(v.kind.event.title() + " " + v.id + ", planning", e);
            cancel(v, "error");
        }
    }

    private void planned(Volcano v, Mountain m) {
        v.preparing = false;
        v.mountain(m);
        if (v.phase() != Phase.TREMOR) { // stopped in the meantime
            region(v, () -> m.sink(1, () -> plugin.sched().global(() -> over(v, true))));
        }
    }

    private void grow(Volcano v) {
        if (!enter(v, Phase.TREMOR, Phase.GROWTH)) {
            return;
        }
        if (v.answered.compareAndSet(false, true)) {
            v.request.started(v);
        }
        region(v, () -> v.mountain().grow(seconds(v, Phase.GROWTH) * 20, () -> plugin.sched().global(() -> {
            if (enter(v, Phase.GROWTH, Phase.RUMBLE)) {
                region(v, () -> {
                    v.mountain().hot(true);
                    v.kind.play.prepare(v);
                });
            }
        })));
    }

    // ---- the end ---------------------------------------------------------------------

    /** The mountain stands or grows: clean up, put the land back. Global thread. */
    private void sink(Volcano v, boolean aborted) {
        Phase was = v.phase();
        if (was == Phase.SINKING || was == Phase.OVER || !enter(v, was, Phase.SINKING)) {
            return;
        }
        int ticks = aborted ? 40 : seconds(v, Phase.SINKING) * 20;
        plugin.sched().regionLater(v.place().at(0), () -> {
            try {
                v.kind.play.end(v, aborted);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + ", end", e);
            }
            try {
                v.mountain().hot(false);
                v.mountain().sink(ticks, () -> plugin.sched().global(() -> over(v, aborted)));
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + ", sinking", e);
            }
        }, 1L);
    }

    /** Before the mountain grows. The land has not changed yet, but a journal may exist. Global thread. */
    private void cancel(Volcano v, String reason) {
        Phase was = v.force(Phase.SINKING);
        if (was == Phase.SINKING || was == Phase.OVER) {
            return;
        }
        if (v.answered.compareAndSet(false, true)) {
            v.request.failed(reason);
        }
        if (was != Phase.SEARCHING && v.place() != null && !reason.equals("cancelled")) {
            guide.broadcast(v, "announce.cancelled");
        }
        Mountain m = v.mountain();
        if (m != null) {
            region(v, () -> m.sink(1, () -> plugin.sched().global(() -> over(v, true))));
        } else if (!v.preparing) {
            over(v, true);
        }
    }

    /** Its world was unloaded: nothing can be done there any more. The land is the business of Mountains. Global thread. */
    private void lost(Volcano v) {
        plugin.getLogger().info(v.kind.event.title() + " " + v.id + " ends: its world is not loaded any more");
        if (v.answered.compareAndSet(false, true)) {
            v.request.failed("stopped");
        }
        if (v.phase().built()) {
            try {
                v.kind.play.end(v, true);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + ", end", e);
            }
        }
        over(v, true);
    }

    private void over(Volcano v, boolean aborted) {
        if (v.force(Phase.OVER) == Phase.OVER) {
            return;
        }
        if (v.place() != null) {
            finder.release(v.place());
        }
        guide.end();
        List<Score.Row> top = v.score.top();
        if (!aborted) {
            for (Score.Row r : top) {
                plugin.stats().add(r.player, r.name, Stats.Stat.VOLCANOES, 1);
            }
            if (!top.isEmpty() && top.get(0).loot > 0) {
                plugin.stats().add(top.get(0).player, top.get(0).name, Stats.Stat.WINS, 1);
            }
            guide.results(v, top);
        }
        if (v.place() != null) {
            Bukkit.getPluginManager().callEvent(new VolcanoEndEvent(v, aborted));
        }
        synchronized (this) {
            if (current == v) {
                current = null;
            }
        }
        if (v.place() != null) {
            plugin.cycle().over();
        }
    }

    /** Stop the present volcano in any phase; the land comes back. Global thread. @return false when there is none */
    public boolean stop() {
        Volcano v = current;
        if (v == null) {
            return false;
        }
        if (v.phase().built()) {
            sink(v, true);
        } else {
            cancel(v, "stopped");
        }
        return true;
    }

    /** The server stops or the plugin is disabled, on that thread. The mountain itself is put back by Mountains.disable(). */
    public void shutdown() {
        closed = true;
        Volcano v = current;
        guide.end();
        if (v == null) {
            return;
        }
        Phase was = v.force(Phase.OVER);
        if (was.built() && was != Phase.SINKING) {
            try {
                v.kind.play.end(v, true);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + ", end", e);
            }
        }
        if (v.answered.compareAndSet(false, true)) {
            v.request.failed("shutdown");
        }
    }

    // ---- for other parts ---------------------------------------------------------------

    /** Loot may land here: inside the zone, not on somebody's land. Region thread. */
    public boolean mayLand(Location l) {
        Volcano v = current;
        return v != null && v.inZone(l) && (v.place().fixed || !config().getBoolean("place.avoid-claims")
                || plugin.lands().owner(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), l.getBlockX(), l.getBlockY(), l.getBlockZ()) == null);
    }

    /** Placeholders of all texts about an event: event, kind, id, world, x, y, z, phase, time, players, player. */
    public String[] values(Volcano v) {
        Place p = v.place();
        return new String[] {
                "kind", v.kind.name,
                "world", p == null ? "-" : Params.local(config(), "world-names." + p.world.getName(), p.world.getName()),
                "x", p == null ? "-" : String.valueOf(p.x),
                "y", p == null ? "-" : String.valueOf(p.y),
                "z", p == null ? "-" : String.valueOf(p.z),
                "phase", plugin.messages().raw(v.kind.event, "phase." + v.phase().key(), ""),
                "event", plugin.messages().plain("event." + v.kind.event.key()),
                "time", plugin.messages().time(v.secondsLeft()),
                "players", String.valueOf(v.players),
                "player", v.request.byName};
    }

    /** A good place to arrive at, at the edge of the zone: solid ground, two free blocks. Region thread. Null when there is none. */
    Location arrival(Volcano v) {
        Place p = v.place();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 60; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double far = p.radius + 3 + random.nextDouble() * Math.max(1, p.reach - p.radius - 5);
            int x = (int) Math.floor(p.x + 0.5 + Math.cos(angle) * far);
            int z = (int) Math.floor(p.z + 0.5 + Math.sin(angle) * far);
            int y = p.groundAt(x, z);
            if (y == Place.NO_GROUND || Math.abs(y - p.y) > 12 || !p.world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Block under = p.world.getBlockAt(x, y, z);
            if (under.getType().isSolid() && under.getType() != Material.MAGMA_BLOCK && !under.getType().name().equals("CACTUS")
                    && free(under.getRelative(0, 1, 0)) && free(under.getRelative(0, 2, 0))) {
                Location to = new Location(p.world, x + 0.5, y + 1, z + 0.5);
                to.setDirection(p.at(1).toVector().subtract(to.toVector()).setY(0));
                return to;
            }
        }
        return null;
    }

    private static boolean free(Block b) {
        String n = b.getType().name();
        return b.isPassable() && !b.isLiquid() && !n.contains("FIRE") && !n.equals("POWDER_SNOW") && !n.equals("SWEET_BERRY_BUSH");
    }
}
