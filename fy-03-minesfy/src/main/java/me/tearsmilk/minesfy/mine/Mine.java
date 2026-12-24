package me.tearsmilk.minesfy.mine;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One place in the world. Mutable state is guarded by the mine's own monitor. */
public final class Mine {

    public enum Mode { RANDOM, SEQUENCE }

    public enum Region { BUILTIN, WORLDGUARD, NONE }

    /** A mine type somebody ordered. Free orders have no payer and are never refunded. */
    public static final class Order {
        public final String type;
        public final String player;
        /** Another one when the player gets a new id. */
        public volatile UUID payer;
        public final double price;
        public final String currency;

        public Order(String type, String player) {
            this(type, player, null, 0, "");
        }

        public Order(String type, String player, UUID payer, double price, String currency) {
            this.type = type;
            this.player = player;
            this.payer = payer;
            this.price = price;
            this.currency = currency;
        }

        String write() {
            return type + ";" + player + ";" + (payer == null ? "" : payer) + ";" + price + ";" + currency;
        }

        static Order read(String text) {
            String[] p = text.split(";", 5);
            try {
                return p.length < 5 || p[2].isEmpty() ? new Order(p[0], p.length > 1 ? p[1] : "")
                        : new Order(p[0], p[1], UUID.fromString(p[2]), Double.parseDouble(p[3]), p[4]);
            } catch (IllegalArgumentException e) {
                return new Order(p[0], p[1]);
            }
        }
    }

    /** Lines over armour stands, a panel, or a panel with a cube of the current type above it. */
    public enum Look { LINES, PANEL, CUBE }

    /** A panel turns to every player, stands still, or spins. */
    public enum Turn { FOLLOW, STATIC, SPIN }

    public final String id;
    public volatile String name;
    public volatile String world;
    public volatile Cuboid box;

    public volatile Mode mode = Mode.RANDOM;
    public volatile Region region = Region.BUILTIN;
    /** Type id to its own chance; 0 means "by rarity". Replaced as a whole, never edited in place. */
    public volatile Map<String, Double> types = new LinkedHashMap<>();
    public volatile int intervalSeconds = 600;
    public volatile double threshold = 20;
    public volatile boolean needsPermission;
    public volatile boolean shop = true;
    public volatile double resetPrice = -1;
    public volatile double buyerMultiplier = 1;
    public volatile Location spawn;
    public volatile Location hologram;
    public volatile Look look = Look.LINES;
    public volatile Turn turn = Turn.FOLLOW;
    public volatile Location buyer;

    // runtime
    public String current;
    public int total;
    public int broken;
    public long nextReset;
    public int sequence;
    public final Deque<Order> queue = new ArrayDeque<>();
    public boolean resetting;
    public long lastPaidReset;
    /** The order that is being placed right now. It leaves the state file only when the blocks are there. */
    public Order running;
    /** Raised to stop a running reset: the borders changed or the mine was deleted. */
    public volatile int generation;
    /** What was really placed last time. Types can be edited or deleted meanwhile. */
    public volatile Set<Material> placed = EnumSet.noneOf(Material.class);
    public volatile boolean placedLumber;
    /** The WorldGuard region was made by this plugin, so the plugin may remove it. */
    public volatile boolean ownsRegion;

    public Mine(String id, String world, Cuboid box) {
        this.id = id;
        this.name = id;
        this.world = world;
        this.box = box;
    }

    public World world() {
        return Bukkit.getWorld(world);
    }

    public boolean contains(Location at, int padding) {
        return at.getWorld() != null && at.getWorld().getName().equals(world) && box.contains(at, padding);
    }

    public synchronized int left() {
        return Math.max(0, total - broken);
    }

    /** Share of blocks that are still there, 0-100. */
    public synchronized double percent() {
        return total <= 0 ? 0 : Math.max(0D, 100D * (total - broken) / total);
    }

    public synchronized long secondsLeft() {
        return intervalSeconds <= 0 ? -1 : Math.max(0L, (nextReset - System.currentTimeMillis() + 999) / 1000);
    }

    /** A saved point of this mine with its world filled in, or null when the world is not loaded. */
    public Location point(Location saved) {
        World w = world();
        if (saved == null || w == null) {
            return null;
        }
        Location l = saved.clone();
        l.setWorld(w);
        return l;
    }
}
