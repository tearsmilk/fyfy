package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Weighted;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** All fights and the queue. One fight per arena. Every method may be called from any thread. */
public final class FightManager {

    public enum Answer { STARTED, QUEUED, REFUSED }

    private final BossFyPlugin plugin;
    private final Random random = new Random();
    private final Map<String, Fight> byId = new ConcurrentHashMap<>();
    private final Map<String, Fight> byArena = new ConcurrentHashMap<>();
    /** Arena id to the time when the next fight may begin there. */
    private final Map<String, Long> pause = new ConcurrentHashMap<>();
    private final List<FightRequest> queue = new CopyOnWriteArrayList<>();
    private final List<FightObserver> observers = new CopyOnWriteArrayList<>();
    private String lastBoss;
    private volatile boolean closed;

    public FightManager(BossFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void observe(FightObserver o) {
        observers.add(o);
    }

    void observe(String what, Consumer<FightObserver> call) {
        for (FightObserver o : observers) {
            try {
                call.accept(o);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("Fight observer " + o.getClass().getName() + ", " + what, e);
            }
        }
    }

    // ---------------------------------------------------------------- looking

    public Collection<Fight> all() {
        return new ArrayList<>(byArena.values());
    }

    public Fight in(String arena) {
        return arena == null ? null : byArena.get(arena);
    }

    public Fight byId(String id) {
        return id == null ? null : byId.get(id);
    }

    /** The fight this boss, guard or part belongs to; null when it is not ours or its fight is over. */
    public Fight of(Entity e) {
        return byId(plugin.entities().fight(e));
    }

    /** The fight a player stands in, or null. */
    public Fight with(Player p) {
        for (Fight f : byArena.values()) {
            if (f.isPresent(p.getUniqueId())) {
                return f;
            }
        }
        return null;
    }

    public List<FightRequest> queue() {
        return new ArrayList<>(queue);
    }

    // ---------------------------------------------------------------- starting

    /**
     * REFUSED: nothing was accepted and neither spawned() nor failed() will be called. In the other two cases exactly
     * one of them will be, later.
     */
    public synchronized Answer submit(FightRequest r) {
        if (closed || !possible(r)) {
            return Answer.REFUSED;
        }
        boolean full = queue.size() >= plugin.getConfig().getInt("queue.max-size");
        if ((queue.isEmpty() || full) && start(r)) { // who waits for one arena does not block another that is free
            return Answer.STARTED;
        }
        if (full) {
            return Answer.REFUSED;
        }
        queue.add(r);
        return Answer.QUEUED;
    }

    /** Some arena could take this request if it were free. */
    private boolean possible(FightRequest r) {
        for (Arena a : plugin.arenas().all()) {
            if (fits(a, r) && (r.boss != null || pickBoss(a) != null)) {
                return true;
            }
        }
        return false;
    }

    private static boolean fits(Arena a, FightRequest r) {
        return a.ready() && (r.arena == null || a.id.equals(r.arena)) && (r.boss == null || a.allows(r.boss.id));
    }

    public boolean free(Arena a) {
        return a.ready() && !byArena.containsKey(a.id) && pause.getOrDefault(a.id, 0L) <= System.currentTimeMillis();
    }

    private boolean start(FightRequest r) {
        List<Arena> free = new ArrayList<>();
        for (Arena a : plugin.arenas().all()) {
            if (fits(a, r) && free(a) && (r.boss != null || pickBoss(a) != null)) {
                free.add(a);
            }
        }
        if (free.isEmpty()) {
            return false;
        }
        Arena arena = free.get(random.nextInt(free.size()));
        BossType type = r.boss == null ? pickBoss(arena) : r.boss;
        lastBoss = type.id;
        Fight f = new Fight(plugin, arena, type, r);
        byId.put(f.id, f);
        byArena.put(arena.id, f);
        f.begin();
        return true;
    }

    /** By weight, not the same twice in a row when there is a choice. */
    private BossType pickBoss(Arena arena) {
        Weighted<BossType> all = new Weighted<>();
        BossType last = null;
        for (BossType t : plugin.bosses().all()) {
            if (arena.allows(t.id)) {
                if (t.id.equals(lastBoss)) {
                    last = t;
                } else {
                    all.add(t, t.weight);
                }
            }
        }
        if (all.isEmpty() && last != null) {
            all.add(last, last.weight);
        }
        return all.pick(random);
    }

    /** Once a second. */
    public synchronized void tick() {
        for (FightRequest r : queue) {
            if (!possible(r)) {
                queue.remove(r);
                r.failed("no-arena");
            } else if (start(r)) {
                queue.remove(r);
            }
        }
    }

    synchronized void finished(Fight f) {
        byId.remove(f.id);
        byArena.remove(f.arena.id, f);
        pause.put(f.arena.id, System.currentTimeMillis() + plugin.getConfig().getInt("queue.pause-seconds") * 1000L);
    }

    /** Take waiting requests out, for example of one player. @return how many */
    public synchronized int cancel(java.util.function.Predicate<FightRequest> which) {
        int n = 0;
        for (FightRequest r : queue) {
            if (which.test(r)) {
                queue.remove(r);
                r.failed("stopped");
                n++;
            }
        }
        return n;
    }

    public synchronized void shutdown() {
        closed = true;
        cancel(r -> true);
        all().forEach(Fight::shutdown);
        byId.clear();
        byArena.clear();
    }

    /** Not on Folia, worlds cannot be unloaded there. */
    public void unload(World w) {
        for (Fight f : all()) {
            if (f.arena.world.equals(w.getName())) {
                f.worldGone();
            }
        }
    }

    // ---------------------------------------------------------------- players

    /** Why the player may not join now, a key under "join.", or null. */
    public String refusal(Player p, Fight f) {
        if (f == null || f.state() == Fight.State.ENDED) {
            return "nothing";
        }
        if (f.isPresent(p.getUniqueId())) {
            return "already";
        }
        return plugin.combat().fighting(p) ? "combat" : null;
    }

    /** On the thread of the player. */
    public void join(Player p, Fight f) {
        String no = refusal(p, f);
        if (no != null) {
            plugin.messages().send(p, "join." + no);
            return;
        }
        int warmup = plugin.getConfig().getInt("join.warmup-seconds");
        if (warmup <= 0 || p.hasPermission("bossfy.admin")) {
            enter(p, f);
            return;
        }
        plugin.messages().send(p, "join.wait", "time", plugin.messages().time(warmup));
        Location from = p.getLocation();
        plugin.sched().entityLater(p, () -> {
            Location now = p.getLocation();
            if (!now.getWorld().equals(from.getWorld()) || now.distanceSquared(from) > 1) {
                plugin.messages().send(p, "join.moved");
            } else {
                String late = refusal(p, f);
                if (late != null) {
                    plugin.messages().send(p, "join." + late);
                } else {
                    enter(p, f);
                }
            }
        }, warmup * 20L);
    }

    private void enter(Player p, Fight f) {
        Location to = f.arena.randomEntry(random);
        if (to != null) {
            p.leaveVehicle();
            p.setFallDistance(0);
            Compat.teleport(p, to);
            plugin.messages().send(p, "join.done", f.values());
        }
    }

    /** To the exit of the arena. On the thread of the player. */
    public void leave(Player p, Arena a) {
        Location to = a.exitSpot();
        if (to == null) {
            World w = a.world();
            to = (w == null ? Bukkit.getWorlds().get(0) : w).getSpawnLocation().add(0.5, 0, 0.5);
        }
        p.setFallDistance(0);
        if (a.contains(to)) { // the arena stands on the spawn of the world
            beside(p, a, to, 0);
        } else {
            Compat.teleport(p, to);
        }
    }

    /** To the ground a few blocks outside the walls, trying one side after another. */
    private void beside(Player p, Arena a, Location last, int n) {
        World w = last.getWorld();
        int[] at = a.box.beside(n);
        if (at == null) {
            Compat.teleport(p, last);
            return;
        }
        plugin.chunks().load(w, at[0] >> 4, at[1] >> 4, true, ok -> {
            Location to = ok ? ground(w, at[0], a.bossSpot() == null ? a.box.minY : a.bossSpot().getBlockY(), at[1]) : null;
            if (ok) {
                plugin.chunks().release(w, at[0] >> 4, at[1] >> 4);
            }
            if (to == null || plugin.arenas().at(to) != null) {
                beside(p, a, last, n + 1);
            } else {
                Compat.teleport(p, to);
            }
        });
    }

    /** A dry place to stand on, the nearest to this height where the world has a roof. */
    private static Location ground(World w, int x, int y, int z) {
        boolean roof = w.getEnvironment() == World.Environment.NETHER;
        int top = roof ? y : w.getHighestBlockYAt(x, z) + 1;
        for (int i = 0; i < (roof ? 60 : 1); i++) {
            int at = top + ((i & 1) == 0 ? i / 2 : -i / 2 - 1);
            Block under = w.getBlockAt(x, at - 1, z);
            Block feet = w.getBlockAt(x, at, z);
            if (under.getType().isSolid() && !under.getType().name().matches(".*(LEAVES|MAGMA_BLOCK|CACTUS|CAMPFIRE|POWDER_SNOW)")
                    && free(feet) && free(feet.getRelative(0, 1, 0))) {
                return new Location(w, x + 0.5, at, z + 0.5);
            }
        }
        return null;
    }

    private static boolean free(Block b) {
        return b.isPassable() && !b.isLiquid() && !b.getType().name().endsWith("FIRE");
    }

    // ---------------------------------------------------------------- announcements

    /** To everybody online; a click takes the player to the arena while that is possible. */
    void announce(Fight f, String key) {
        String text = plugin.messages().raw(key, "");
        if (text.isEmpty()) {
            return;
        }
        boolean click = plugin.getConfig().getBoolean("join.enabled") && f.result() == null && f.state() != Fight.State.ENDED;
        String line = Messages.shared(plugin.messages().raw("prefix", "") + text, f.values());
        String hint = click ? Messages.shared(plugin.messages().raw("announce.click", ""), f.values()) : "";
        BaseComponent[] parts = TextComponent.fromLegacyText(line + (hint.isEmpty() ? "" : " " + hint));
        if (click) {
            HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(
                    Messages.shared(plugin.messages().raw("announce.hover", ""), f.values()))));
            for (BaseComponent c : parts) {
                c.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/boss join " + f.arena.id));
                c.setHoverEvent(hover);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.spigot().sendMessage(parts);
        }
        Bukkit.getConsoleSender().sendMessage(line);
    }
}
