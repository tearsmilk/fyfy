package me.tearsmilk.systematic.api;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.function.BiFunction;

/** The way in for other plugins: every mechanic of the server has one method here. */
public final class Systematic {

    private static final Pebbles OFF = new Off();
    private static volatile Pebbles pebbles = OFF;

    private Systematic() {}

    /** The physical currency. Never null; {@link Pebbles#isReady()} says whether it works. */
    public static Pebbles pebbles() {
        return pebbles;
    }

    /** Set by the plugin itself. */
    public static void pebbles(Pebbles next) {
        pebbles = next == null ? OFF : next;
    }

    private static final Credits NO_CREDITS = new Credits() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public long balance(UUID player) {
            return 0;
        }

        @Override
        public long give(UUID player, String name, long amount, String reason) {
            return -1;
        }

        @Override
        public long take(UUID player, String name, long amount, String reason) {
            return -1;
        }
    };
    private static volatile Credits credits = NO_CREDITS;

    /** The credits. Never null; {@link Credits#isReady()} says whether they work. */
    public static Credits credits() {
        return credits;
    }

    /** Set by the plugin itself. */
    public static void credits(Credits next) {
        credits = next == null ? NO_CREDITS : next;
    }

    /** Whole credits of a player, 0 while the plugin is off. */
    public static long credits(UUID player) {
        return credits.balance(player);
    }

    private static final Titles NO_TITLES = new Titles() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public boolean isTitleTag(org.bukkit.inventory.ItemStack item) {
            return false;
        }

        @Override
        public String tagTitleId(org.bukkit.inventory.ItemStack item) {
            return null;
        }

        @Override
        public String text(String titleId) {
            return null;
        }

        @Override
        public String rarity(String titleId) {
            return null;
        }

        @Override
        public int rarityOrder(String titleId) {
            return 0;
        }

        @Override
        public String activeTitle(UUID player) {
            return "";
        }

        @Override
        public String activeTitleId(UUID player) {
            return "";
        }

        @Override
        public boolean give(UUID player, String name, String titleId, String reason) {
            return false;
        }

        @Override
        public boolean transfer(org.bukkit.inventory.ItemStack tag, UUID newOwner, String name, String reason) {
            return false;
        }
    };
    private static volatile Titles titles = NO_TITLES;

    /** The titles. Never null; {@link Titles#isReady()} says whether they work. */
    public static Titles titles() {
        return titles;
    }

    /** Set by the plugin itself. */
    public static void titles(Titles next) {
        titles = next == null ? NO_TITLES : next;
    }

    private static final Traps NO_TRAPS = new Traps() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public boolean isTrap(ItemStack item) {
            return false;
        }

        @Override
        public ItemStack create(int amount) {
            throw new IllegalStateException("Systematic is off");
        }

        @Override
        public boolean canTrapAt(org.bukkit.Location at) {
            return false;
        }

        @Override
        public void blockArea(String id, org.bukkit.World world, int x1, int y1, int z1, int x2, int y2, int z2) {
            PENDING_AREAS.put(id, new Object[] {world.getName(), x1, y1, z1, x2, y2, z2});
        }

        @Override
        public void unblockArea(String id) {
            PENDING_AREAS.remove(id);
        }

        @Override
        public java.util.Map<String, String> blockedAreas() {
            return java.util.Map.of();
        }

        @Override
        public boolean isTrapBlock(org.bukkit.block.Block block) {
            return false;
        }

        @Override
        public boolean isInsideTrap(org.bukkit.Location at) {
            return false;
        }

        @Override
        public boolean place(Player player) {
            return false;
        }

        @Override
        public boolean place(Player player, String type) {
            return false;
        }

        @Override
        public java.util.List<String> types() {
            return java.util.List.of();
        }

        @Override
        public ItemStack create(String type, int amount) {
            throw new IllegalStateException("Systematic is off");
        }

        @Override
        public ItemStack createEscape(int amount) {
            throw new IllegalStateException("Systematic is off");
        }

        @Override
        public boolean isEscapeItem(ItemStack item) {
            return false;
        }

        @Override
        public String trapType(ItemStack item) {
            return null;
        }
    };
    /** Areas given while the plugin was still off: they are taken over when it starts. */
    private static final java.util.Map<String, Object[]> PENDING_AREAS = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile Traps traps = NO_TRAPS;

    /** The traps. Never null; {@link Traps#isReady()} says whether they work. */
    public static Traps traps() {
        return traps;
    }

    /** Set by the plugin itself; areas given before are handed over. */
    public static void traps(Traps next) {
        traps = next == null ? NO_TRAPS : next;
        if (next != null) {
            for (java.util.Map.Entry<String, Object[]> e : PENDING_AREAS.entrySet()) {
                Object[] a = e.getValue();
                org.bukkit.World w = org.bukkit.Bukkit.getWorld((String) a[0]);
                if (w != null) {
                    next.blockArea(e.getKey(), w, (int) a[1], (int) a[2], (int) a[3], (int) a[4], (int) a[5], (int) a[6]);
                }
            }
            PENDING_AREAS.clear();
        }
    }

    private static volatile BiFunction<UUID, String, String> values;

    /**
     * A value for a tab or a scoreboard, the same as %systematic_NAME%: title (the active one with colours, "" none),
     * title_id, title_rarity, title_count, credits, pebble_count,
     * trade_count (finished trades), pebble_stored (in his special chests), pebble_top_1_name, pebble_top_1_count and so on.
     *
     * @return null when there is no such value or the plugin is off
     */
    public static String value(UUID player, String name) {
        BiFunction<UUID, String, String> v = values;
        return v == null ? null : v.apply(player, name);
    }

    /** Set by the plugin itself. */
    public static void values(BiFunction<UUID, String, String> next) {
        values = next;
    }

    /** The plugin is not enabled. */
    private static final class Off implements Pebbles {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public boolean isPebble(ItemStack item) {
            return false;
        }

        @Override
        public ItemStack create(int amount) {
            throw new IllegalStateException("Systematic is off");
        }

        @Override
        public ItemStack icon(int amount) {
            throw new IllegalStateException("Systematic is off");
        }

        @Override
        public int count(Player player) {
            return 0;
        }

        @Override
        public int room(Player player) {
            return 0;
        }

        @Override
        public boolean take(Player player, int amount, String reason) {
            return false;
        }

        @Override
        public long hold(Player player, int amount, String reason) {
            return 0;
        }

        @Override
        public boolean confirm(long hold) {
            return false;
        }

        @Override
        public boolean release(long hold) {
            return false;
        }

        @Override
        public boolean wasConfirmed(long hold) {
            return false;
        }

        @Override
        public boolean give(Player player, int amount, String reason) {
            return false;
        }

        @Override
        public boolean send(UUID player, String name, int amount, String reason) {
            return false;
        }
    }
}
