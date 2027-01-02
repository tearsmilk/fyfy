package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.EndReason;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.StartResult;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Times;
import me.tearsmilk.rainfy.zone.Zone;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The life of rains: countdown, clock, end, the timer of automatic rains and the queue.
 * start(), stop() and the clock belong to the main thread (global thread on Folia).
 */
public final class RainService {

    private final RainFyPlugin plugin;
    private final List<ActiveRain> active = new CopyOnWriteArrayList<>();
    private long clock;
    private volatile int untilAuto = -1;
    private int queuePause;
    /** The pause is there because another plugin or the limit refused the order, not to rest between rains. */
    private boolean refused;
    private long secondStarted;
    private volatile boolean lagging;

    public RainService(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public Collection<ActiveRain> active() {
        return active;
    }

    /** Announced or running rain of this zone, or null. Zone ids are those of {@link Zone#id}. */
    public ActiveRain in(String zoneId) {
        for (ActiveRain r : active) {
            if (r.zone.id.equalsIgnoreCase(zoneId)) {
                return r;
            }
        }
        return null;
    }

    /** The server is too slow to spawn more things. */
    boolean lagging() {
        return lagging;
    }

    /** Seconds until the next automatic rain, or -1 when they are off. */
    public int secondsUntilAuto() {
        return untilAuto;
    }

    // ------------------------------------------------------------------ start and stop

    /**
     * Main (global) thread only.
     *
     * @param zoneText  see Zones.resolve; null = the zones of the rain, then default-zone
     * @param duration  ticks, 0 = as in the rain file
     * @param countdown whether to announce first
     * @param order     the queue entry it came from, or null
     * @param starter   shown in the log, may be null
     */
    public StartResult start(Rain rain, String zoneText, int duration, boolean countdown, QueuedRain order, String starter) {
        if (rain == null) {
            return StartResult.UNKNOWN_RAIN;
        }
        Zone zone = zone(rain, zoneText);
        if (zone == null) {
            return StartResult.UNKNOWN_ZONE;
        }
        if (in(zone.id) != null) {
            return StartResult.ALREADY;
        }
        if (active.size() >= Math.max(1, plugin.getConfig().getInt("limits.max-active", 3))) {
            return StartResult.TOO_MANY;
        }
        int before = countdown ? Times.ticks(plugin.getConfig().getString("announce.countdown"), 1200) : 0;
        ActiveRain r = new ActiveRain(rain, zone, duration > 0 ? duration : rain.rollDuration(), before, order, starter);
        if (before > 0) {
            if (!plugin.dispatcher().event(new RainContext(r, Trigger.ON_ANNOUNCE))) {
                return StartResult.CANCELLED;
            }
            active.add(r);
            broadcast(r, "announce");
            plugin.dispatcher().actions(r, new RainContext(r, Trigger.ON_ANNOUNCE).var("seconds", r.secondsLeft()),
                    rain.blocks(Trigger.ON_ANNOUNCE));
            return StartResult.OK;
        }
        active.add(r);
        return begin(r) ? StartResult.OK : StartResult.CANCELLED;
    }

    /** The zone a rain would start in: the given one, a random one of its own that exists (a free one first), or default-zone. */
    public Zone zone(Rain rain, String zoneText) {
        if (zoneText != null && !zoneText.isEmpty()) {
            return plugin.zones().resolve(zoneText);
        }
        if (!rain.zones.isEmpty()) {
            List<Zone> all = new java.util.ArrayList<>();
            List<Zone> free = new java.util.ArrayList<>();
            for (String text : rain.zones) {
                Zone zone = plugin.zones().resolve(text);
                if (zone != null) {
                    all.add(zone);
                    if (in(zone.id) == null) {
                        free.add(zone);
                    }
                }
            }
            List<Zone> from = free.isEmpty() ? all : free;
            return from.isEmpty() ? null : from.get(ThreadLocalRandom.current().nextInt(from.size()));
        }
        return plugin.zones().resolve(plugin.getConfig().getString("default-zone", "global"));
    }

    private boolean begin(ActiveRain r) {
        r.countdown = 0;
        if (!plugin.dispatcher().event(new RainContext(r, Trigger.ON_START))) {
            stop(r, EndReason.CANCELLED);
            return false;
        }
        r.phase = ActiveRain.Phase.RUNNING;
        broadcast(r, "start");
        plugin.getLogger().info("Rain " + r.id() + " started in " + r.zone() + " for " + r.durationSeconds() + " s"
                + (r.starter == null ? "" : " by " + r.starter));
        pulseAll();
        return true;
    }

    /** Main (global) thread only. Drops disappear, weather is put back, nothing of the rain is left. */
    public void stop(ActiveRain r, EndReason reason) {
        if (r.phase == ActiveRain.Phase.ENDED) {
            return;
        }
        boolean ran = r.phase == ActiveRain.Phase.RUNNING;
        r.last = new java.util.ArrayList<>(r.inside);
        r.phase = ActiveRain.Phase.ENDED;
        active.remove(r);
        boolean closing = reason == EndReason.SHUTDOWN;
        // A paid rain that did not get its time is not lost.
        if (r.order != null && (closing || reason == EndReason.RELOAD || reason == EndReason.CANCELLED)) {
            plugin.queue().giveBack(r.order);
            queuePause = reason == EndReason.CANCELLED ? 60 : 10;
            refused = reason == EndReason.CANCELLED;
        } else if (r.order != null && !ran) {
            plugin.shop().purchases().refund(r.order); // stopped by a command before it began
        }
        if (r.order != null) {
            plugin.queue().finished();
        }
        if (ran) {
            RainContext ctx = new RainContext(r, Trigger.ON_END).var("reason", reason.name());
            attempt(() -> plugin.dispatcher().event(ctx));
            if (!closing) { // whatever goes wrong in the texts, the cleaning below must happen
                attempt(() -> broadcast(r, "end"));
                attempt(() -> plugin.dispatcher().actions(r, ctx, r.rain.blocks(Trigger.ON_END)));
                attempt(() -> top(r));
            }
        } else if (!closing) {
            attempt(() -> broadcast(r, "cancelled"));
        }
        for (Drop d : r.drops) {
            if (closing) {
                attempt(d::removeNow);
            } else {
                d.remove();
            }
        }
        for (Player p : plugin.tracker().touched()) {
            if (closing) {
                attempt(() -> plugin.tracker().release(p, r));
            } else {
                plugin.sched().run(p, () -> plugin.tracker().release(p, r));
            }
        }
        plugin.getLogger().info("Rain " + r.id() + " ended (" + reason.name().toLowerCase(java.util.Locale.ROOT) + ")");
    }

    /** On Folia a stopping server may refuse calls from this thread; everything is thrown away then anyway. */
    private void attempt(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            plugin.getLogger().log(plugin.isEnabled() ? Level.WARNING : Level.FINE, "Error at the end of a rain", e);
        }
    }

    public void stopAll(EndReason reason) {
        List<ActiveRain> all = new java.util.ArrayList<>(active);
        java.util.Collections.reverse(all); // the oldest last: interrupted orders keep their turn
        for (ActiveRain r : all) {
            stop(r, reason);
        }
    }

    private void top(ActiveRain r) {
        List<UUID> top = r.top();
        int lines = plugin.getConfig().getInt("announce.top", 3);
        if (!top.isEmpty() && lines > 0) {
            for (Player p : audience(r)) {
                p.sendMessage(Messages.format(null, plugin.messages().plain("event.top-title"), "rain", r.name()));
                for (int i = 0; i < Math.min(lines, top.size()); i++) {
                    p.sendMessage(Messages.format(null, plugin.messages().plain("event.top-line"), "place", String.valueOf(i + 1),
                            "player", r.nameOf(top.get(i)), "score", String.valueOf(r.score(top.get(i)))));
                }
            }
        }
        for (Block b : r.rain.blocks(Trigger.ON_TOP_PLAYER)) {
            int place = (int) b.at;
            Player p = place >= 1 && place <= top.size() ? Bukkit.getPlayer(top.get(place - 1)) : null;
            if (p != null) {
                plugin.sched().run(p, () -> plugin.dispatcher().fire(r,
                        new RainContext(r, Trigger.ON_TOP_PLAYER).player(p).var("place", place), Dispatcher.only(b)));
            }
        }
    }

    // ------------------------------------------------------------------ clock

    /** Every tick on the main (global) thread. */
    public void tick() {
        clock++;
        for (ActiveRain r : active) {
            if (r.phase == ActiveRain.Phase.ANNOUNCED) {
                countdown(r);
            } else if (r.phase == ActiveRain.Phase.RUNNING) {
                advance(r);
            }
        }
        if (clock % PlayerTracker.PULSE == 0 && !(active.isEmpty() && plugin.tracker().idle())) {
            pulseAll();
        }
        if (clock % 20 == 0) {
            long now = System.nanoTime();
            double minTps = plugin.getConfig().getDouble("limits.pause-below-tps", 14);
            lagging = minTps > 0 && secondStarted != 0 && now - secondStarted > 20e9 / minTps;
            secondStarted = now;
            fromQueue();
            automatic();
        }
    }

    private void pulseAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().run(p, () -> plugin.tracker().pulse(p));
        }
    }

    private void countdown(ActiveRain r) {
        r.countdown--;
        if (r.countdown <= 0) {
            begin(r);
        } else if (r.countdown % 20 == 0 && plugin.getConfig().getIntegerList("announce.remind").contains(r.countdown / 20)) {
            broadcast(r, "countdown");
        }
    }

    private void advance(ActiveRain r) {
        int age = ++r.age;
        if (!r.startActionsDone && age >= 3) { // the pulse of begin() has let the players in by now
            r.startActionsDone = true;
            plugin.dispatcher().actions(r, new RainContext(r, Trigger.ON_START), r.rain.blocks(Trigger.ON_START));
        }
        if (age % 20 == 0) {
            plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_SECOND).var("second", age / 20));
        }
        for (Block b : r.rain.blocks(Trigger.ON_INTERVAL)) {
            if (b.every > 0 && age % b.every == 0 && r.running()) { // an action before this one may have stopped the rain
                plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_INTERVAL), Dispatcher.only(b));
            }
        }
        List<Block> phases = r.rain.blocks(Trigger.ON_PHASE);
        for (int i = 0; i < phases.size() && r.startActionsDone && r.running(); i++) {
            if (age * 100D / r.duration >= phases.get(i).at && r.phasesDone.add(i)) {
                plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_PHASE).var("percent", (int) phases.get(i).at),
                        Dispatcher.only(phases.get(i)));
            }
        }
        if (age >= r.duration && r.running()) {
            stop(r, EndReason.TIME);
            refused = false;
            queuePause = Math.max(queuePause, Times.ticks(plugin.getConfig().getString("queue.gap"), 600) / 20);
        }
    }

    // ------------------------------------------------------------------ queue and timer

    private void fromQueue() {
        if (queuePause > 0) {
            queuePause--;
            return;
        }
        refused = false;
        for (QueuedRain q : plugin.queue().all()) {
            Rain rain = plugin.rains().get(q.rain);
            Zone zone = rain == null ? null : zone(rain, q.zone);
            if (zone == null || in(zone.id) != null || Bukkit.getOnlinePlayers().isEmpty()) {
                continue; // its rain or region is missing now, or it is not its turn
            }
            StartResult result = start(rain, zone.id, 0, true, q, q.buyerName);
            if (result == StartResult.OK) {
                plugin.queue().remove(q);
                return;
            }
            refused = true;
            if (result == StartResult.TOO_MANY) {
                break;
            }
            // another plugin refused this one: that must not hold up everybody behind it
        }
        if (refused) {
            queuePause = 60;
        }
    }

    /** Read schedule.* again and start counting from the beginning. */
    public void resetTimer() {
        if (!plugin.getConfig().getBoolean("schedule.enabled", true)) {
            untilAuto = -1;
            return;
        }
        String[] every = plugin.getConfig().getString("schedule.every", "60m").split("-");
        int min = Math.max(200, Times.ticks(every[0], 72000)) / 20;
        int max = Math.max(min, Times.ticks(every[every.length - 1], 72000) / 20);
        untilAuto = ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private void automatic() {
        if (untilAuto < 0) {
            return;
        }
        if (untilAuto > 0) {
            untilAuto--;
            return;
        }
        int online = Bukkit.getOnlinePlayers().size();
        if (!active.isEmpty() || online < plugin.getConfig().getInt("schedule.min-players", 1) || orderIsNext()) {
            return; // due: starts as soon as there are enough players, no other rain and no order
        }
        List<String> only = plugin.getConfig().getStringList("schedule.rains");
        Rain rain = plugin.rains().random(r -> (only.isEmpty() || only.contains(r.id)) && online >= r.minPlayers && zone(r, null) != null);
        if (rain != null) {
            start(rain, null, 0, true, null, "schedule");
        }
        resetTimer();
    }

    /** An order that can fall only waits for the pause between rains: a rain of the timer must not jump the queue. */
    private boolean orderIsNext() {
        if (!refused) {
            for (QueuedRain q : plugin.queue().all()) {
                Rain rain = plugin.rains().get(q.rain);
                if (rain != null && zone(rain, q.zone) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ texts

    private Collection<? extends Player> audience(ActiveRain r) {
        if (!plugin.getConfig().getString("announce.to", "all").equalsIgnoreCase("zone")) {
            return Bukkit.getOnlinePlayers();
        }
        List<Player> out = new java.util.ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (r.contains(p.getLocation())) {
                out.add(p);
            }
        }
        return out;
    }

    private void broadcast(ActiveRain r, String key) {
        String sound = plugin.getConfig().getString("announce.sounds." + key, "");
        for (Player p : audience(r)) {
            tell(p, r, key);
            if (!sound.isEmpty()) {
                plugin.sched().run(p, () -> Compat.sound(p, p.getLocation(), sound, 1f, 1f));
            }
        }
    }

    /** A line about this rain: from its own "texts" or from event.key of the language file. */
    void tell(Player p, ActiveRain r, String key) {
        String own = r.rain.texts.get(key);
        plugin.messages().sendRaw(p, own != null ? own : plugin.messages().plain(
                key.equals("announce") && r.order != null && r.buyer() != null ? "event.announce-bought" : "event." + key),
                "rain", r.name(), "zone", r.zoneName(), "time", Times.clock(r.secondsLeft()), "seconds", String.valueOf(r.secondsLeft()),
                "duration", Times.clock(r.durationSeconds()), "buyer", r.buyer() == null ? "" : r.buyer(),
                "rarity", plugin.messages().plain("rarity." + r.rarity()));
    }
}
