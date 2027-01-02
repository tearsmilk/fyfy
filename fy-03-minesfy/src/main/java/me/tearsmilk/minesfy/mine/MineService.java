package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Timers, the choice of the next type and resets. */
public final class MineService {

    private final MinesFyPlugin plugin;

    public MineService(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Once a second. */
    public void tick() {
        boolean empty = Bukkit.getOnlinePlayers().isEmpty();
        List<Integer> warn = plugin.getConfig().getIntegerList("reset.countdown");
        for (Mine m : plugin.store().mines()) {
            boolean due;
            long left;
            synchronized (m) {
                if (m.resetting || m.world() == null) {
                    continue; // the counters belong to the running reset
                }
                if (m.intervalSeconds > 0 && m.nextReset <= 0) {
                    m.nextReset = System.currentTimeMillis() + m.intervalSeconds * 1000L;
                }
                if (empty && plugin.getConfig().getBoolean("reset.pause-when-empty", true) && m.current != null) {
                    m.nextReset = Math.max(m.nextReset, System.currentTimeMillis() + 1000L);
                    continue;
                }
                left = m.secondsLeft();
                due = left == 0 || m.current == null || m.total > 0 && m.threshold > 0 && m.percent() <= m.threshold;
            }
            if (due) {
                reset(m, null);
            } else if (warn.contains((int) left)) {
                announce(m, "reset.soon", "time", String.valueOf(left));
            }
        }
    }

    // ---- choosing the type -------------------------------------------------

    /**
     * Chance of every type of the mine in percent. A type with its own number uses
     * it; the others share the chance of their rarity, so adding a second legendary
     * mine does not make legendary mines twice as frequent.
     */
    public Map<MineType, Double> chances(Mine m) {
        Map<String, Integer> sharing = new LinkedHashMap<>();
        Map<MineType, Double> weights = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : m.types.entrySet()) {
            MineType t = plugin.store().type(e.getKey());
            if (t != null && t.usable()) {
                weights.put(t, e.getValue());
                if (e.getValue() <= 0) {
                    sharing.merge(t.rarity, 1, Integer::sum);
                }
            }
        }
        double sum = 0;
        for (Map.Entry<MineType, Double> e : weights.entrySet()) {
            if (e.getValue() <= 0) {
                e.setValue(plugin.store().rarity(e.getKey().rarity).chance / sharing.get(e.getKey().rarity));
            }
            sum += e.getValue();
        }
        for (Map.Entry<MineType, Double> e : weights.entrySet()) {
            e.setValue(sum <= 0 ? 100D / weights.size() : e.getValue() * 100D / sum);
        }
        return weights;
    }

    /** The type that is certain to come next, or null when it will be drawn. */
    public MineType known(Mine m) {
        synchronized (m) {
            for (Mine.Order o : m.queue) {
                MineType t = plugin.store().type(o.type);
                if (t != null && t.usable()) {
                    return t;
                }
            }
            List<MineType> list = new ArrayList<>(chances(m).keySet());
            if (list.size() == 1) {
                return list.get(0);
            }
            return m.mode == Mine.Mode.SEQUENCE && !list.isEmpty() ? list.get(m.sequence % list.size()) : null;
        }
    }

    private MineType choose(Mine m, Random random) {
        Map<MineType, Double> chances = chances(m);
        if (chances.isEmpty()) {
            return null;
        }
        if (m.mode == Mine.Mode.SEQUENCE) {
            List<MineType> list = new ArrayList<>(chances.keySet());
            return list.get(m.sequence++ % list.size());
        }
        double r = random.nextDouble() * 100D;
        MineType last = null;
        for (Map.Entry<MineType, Double> e : chances.entrySet()) {
            last = e.getKey();
            r -= e.getValue();
            if (r < 0) {
                break;
            }
        }
        return last;
    }

    // ---- reset -------------------------------------------------------------

    /**
     * Only a few mines are filled at the same time. The others wait here, so fifty
     * mines that become due together do not hit the server in one tick.
     */
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private int active;

    private void enqueue(Runnable start) {
        synchronized (waiting) {
            if (active >= Math.max(1, plugin.getConfig().getInt("reset.parallel", 2))) {
                waiting.add(start);
                return;
            }
            active++;
        }
        start.run();
    }

    private void release() {
        Runnable next;
        synchronized (waiting) {
            next = waiting.poll();
            if (next == null) {
                active--;
            }
        }
        if (next != null) {
            plugin.sched().globalLater(next, 1L);
        }
    }

    /**
     * @param forced a type to use this time, or null for the queue / the usual choice
     * @return false when a reset is already running or the mine has nothing to place
     */
    public boolean reset(Mine m, MineType forced) {
        MineType type = forced;
        List<Mine.Order> lost = new ArrayList<>();
        synchronized (m) {
            if (m.resetting || m.world() == null || !plugin.store().registered(m)) {
                return false;
            }
            Mine.Order order = null;
            Iterator<Mine.Order> it = m.queue.iterator();
            while (type == null && it.hasNext()) {
                Mine.Order o = it.next();
                MineType t = plugin.store().type(o.type);
                if (t != null && t.usable()) {
                    order = o;
                    type = t;
                    it.remove();
                } else if (t == null && !plugin.store().typeFileExists(o.type)) {
                    lost.add(o);
                    it.remove();
                } // otherwise the type is only broken for now: the order keeps waiting
            }
            if (type == null) {
                type = choose(m, new Random());
            }
            if (type == null) {
                m.nextReset = System.currentTimeMillis() + Math.max(30, m.intervalSeconds) * 1000L;
            } else {
                m.resetting = true;
                m.running = order;
            }
        }
        lost.forEach(o -> refund(m, o));
        if (type == null) {
            return false;
        }
        MineType chosen = type;
        enqueue(() -> fill(m, chosen));
        return true;
    }

    private void fill(Mine m, MineType type) {
        World world = m.world();
        Cuboid box = m.box;
        int generation = m.generation;
        BooleanSupplier wanted = () -> m.generation == generation && plugin.store().registered(m);
        if (world == null || !wanted.getAsBoolean()) {
            finished(m, type, -1);
            return;
        }
        Set<Material> ours = EnumSet.noneOf(Material.class);
        ours.addAll(m.placed);
        ours.addAll(type.materials());
        for (String id : m.types.keySet()) {
            MineType t = plugin.store().type(id);
            if (t != null) {
                ours.addAll(t.materials());
            }
        }
        if (!type.lumber) {
            keepClear(m, generation);
        }
        int share = plugin.getConfig().getInt("reset.blocks-per-tick", 6000) / Math.max(1, plugin.getConfig().getInt("reset.parallel", 2));
        // A few ticks for the players to leave before the blocks appear.
        plugin.sched().globalLater(() -> new Filler(plugin.sched(), world, box, type, ours, share, wanted,
                placed -> finished(m, type, placed)).start(), 5L);
    }

    private void finished(Mine m, MineType type, int placed) {
        Mine.Order paid;
        synchronized (m) {
            paid = m.running;
            m.running = null;
            m.resetting = false;
            if (placed >= 0) {
                m.current = type.id;
                m.placed = EnumSet.copyOf(type.materials());
                m.placedLumber = type.lumber;
                m.total = placed;
                m.broken = 0;
                m.nextReset = System.currentTimeMillis() + m.intervalSeconds * 1000L;
            } else {
                Set<Material> both = EnumSet.copyOf(type.materials()); // half of it may already stand there
                both.addAll(m.placed);
                m.placed = both;
                if (paid != null) {
                    m.queue.addFirst(paid); // not delivered
                }
            }
        }
        release();
        if (placed < 0) {
            if (plugin.store().registered(m)) {
                reset(m, null); // the borders changed on the way
            } else {
                refundAll(m);
            }
            return;
        }
        freeStuck(m);
        announce(m, paid == null ? "reset.done" : "reset.done-paid", "type", type.name,
                "rarity", plugin.store().rarity(type.rarity).name, "player", paid == null ? "" : paid.player);
        if (paid != null) {
            plugin.store().saveState();
        }
        plugin.displays().update(m);
    }

    // ---- refunds -----------------------------------------------------------

    /** Give the money back for an order that cannot be delivered any more. */
    private void refund(Mine m, Mine.Order o) {
        if (o.payer == null || o.price <= 0) {
            return;
        }
        OfflinePlayer payer = Bukkit.getOfflinePlayer(o.payer);
        Economy economy = plugin.economy().resolve(o.currency);
        if (economy == null || !economy.deposit(payer, o.price)) {
            plugin.getLogger().severe("Could not refund " + o.price + " (" + o.currency + ") to " + o.player + " for " + o.type + " in mine " + m.id);
            return;
        }
        plugin.getLogger().info("Refunded " + o.price + " to " + o.player + " for " + o.type + " in mine " + m.id);
        Player online = payer.getPlayer();
        if (online != null) {
            plugin.messages().send(online, "shop.refunded", "price", plugin.shop().money(economy, o.price), "mine", m.name);
        }
    }

    /** @param type only orders of this type */
    public void refund(Mine m, String type) {
        List<Mine.Order> lost = new ArrayList<>();
        synchronized (m) {
            m.queue.removeIf(o -> o.type.equals(type) && lost.add(o));
        }
        lost.forEach(o -> refund(m, o));
        if (!lost.isEmpty()) {
            plugin.store().saveState();
        }
    }

    public void refundAll(Mine m) {
        List<Mine.Order> lost;
        synchronized (m) {
            lost = new ArrayList<>(m.queue);
            m.queue.clear();
        }
        lost.forEach(o -> refund(m, o));
    }

    // ---- people inside -----------------------------------------------------

    /** Move everybody out, and again every half a second until the blocks are placed. */
    private void keepClear(Mine m, int generation) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                Location at = p.getLocation();
                if (p.getGameMode() != GameMode.SPECTATOR && (m.contains(at, 0) || m.contains(at.clone().add(0, 1, 0), 0))) {
                    moveOut(p, m);
                }
            });
        }
        plugin.sched().globalLater(() -> {
            boolean on;
            synchronized (m) {
                on = m.resetting;
            }
            if (on && m.generation == generation) {
                keepClear(m, generation);
            }
        }, 10L);
    }

    private void freeStuck(Mine m) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> freeIfStuck(p, m));
        }
    }

    /** Also used when somebody joins who logged out inside. Runs on the player's thread. */
    public void freeIfStuck(Player p, Mine m) {
        Location at = p.getLocation();
        if (p.getGameMode() != GameMode.SPECTATOR && m.contains(at, 1)
                && (at.getBlock().getType().isOccluding() || at.clone().add(0, 1, 0).getBlock().getType().isOccluding())) {
            moveOut(p, m);
        }
    }

    private void moveOut(Player p, Mine m) {
        Location to = m.point(m.spawn);
        if (to == null) {
            to = beside(m, p.getLocation());
        }
        if (to == null) {
            to = Bukkit.getWorlds().get(0).getSpawnLocation().add(0.5, 0, 0.5);
        }
        p.setFallDistance(0f);
        Compat.teleport(p, to);
        plugin.messages().send(p, "reset.moved");
    }

    /**
     * The nearest place next to the mine where a player can stand, or null. Must run
     * on a thread that owns the blocks around the mine; foreign ones are skipped.
     */
    public Location beside(Mine m, Location from) {
        World w = m.world();
        if (w == null) {
            return null;
        }
        Cuboid b = m.box;
        Location best = null;
        double distance = Double.MAX_VALUE;
        for (int x = b.minX - 3; x <= b.maxX + 3; x++) {
            for (int z = b.minZ - 3; z <= b.maxZ + 3; z++) {
                boolean outside = x < b.minX - 1 || x > b.maxX + 1 || z < b.minZ - 1 || z > b.maxZ + 1;
                double d = (x - from.getX()) * (x - from.getX()) + (z - from.getZ()) * (z - from.getZ());
                Location column = new Location(w, x + 0.5, b.maxY, z + 0.5);
                if (!outside || d >= distance || !w.isChunkLoaded(x >> 4, z >> 4) || !plugin.sched().owns(column)) {
                    continue;
                }
                for (int y = b.maxY + 5; y >= b.minY - 1; y--) {
                    if (safe(w.getBlockAt(x, y, z))) {
                        best = new Location(w, x + 0.5, y, z + 0.5, from.getYaw(), from.getPitch());
                        distance = d;
                        break;
                    }
                }
            }
        }
        return best;
    }

    private static boolean safe(Block feet) {
        Block floor = feet.getRelative(0, -1, 0);
        String name = floor.getType().name();
        return floor.getType().isSolid() && !name.contains("MAGMA") && !name.contains("CACTUS") && !name.contains("CAMPFIRE")
                && feet.isPassable() && !feet.isLiquid() && !feet.getType().name().contains("FIRE")
                && feet.getRelative(0, 1, 0).isPassable() && !feet.getRelative(0, 1, 0).isLiquid();
    }

    /** Tell the players the config chooses: nearby, all or none. */
    public void announce(Mine m, String path, String... values) {
        String who = plugin.getConfig().getString("reset.announce", "nearby");
        if (who.equalsIgnoreCase("none")) {
            return;
        }
        double range = plugin.getConfig().getDouble("reset.announce-radius", 48);
        String[] all = new String[values.length + 4];
        System.arraycopy(values, 0, all, 0, values.length);
        all[values.length] = "mine";
        all[values.length + 1] = m.name;
        all[values.length + 2] = "id";
        all[values.length + 3] = m.id;
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (who.equalsIgnoreCase("all") || p.getWorld().getName().equals(m.world)
                        && m.box.distanceSquared(p.getLocation()) <= range * range) {
                    plugin.messages().send(p, path, all);
                }
            });
        }
    }

    /** A block of the mine is gone. */
    public void mined(Mine m) {
        synchronized (m) {
            if (!m.resetting && m.broken < m.total) {
                m.broken++;
            }
        }
    }

    public boolean mayMine(Player player, Mine m) {
        return !m.needsPermission || player.hasPermission("minesfy.mine." + m.id) || player.hasPermission("minesfy.mine.*");
    }

    /**
     * Whether this block is part of the mine. Judged by what was really placed, so
     * editing or deleting a type does not open the ground under a lumber mine.
     */
    public boolean isContent(Mine m, Material material) {
        return !m.placedLumber && m.total > 0 || m.placed.contains(material);
    }
}
