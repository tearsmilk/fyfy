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

    private static volatile BiFunction<UUID, String, String> values;

    /**
     * A value for a tab or a scoreboard, the same as %systematic_NAME%: pebble_count, pebble_wanted,
     * pebble_price_max, pebble_price_min (of the orders), pebble_price_avg24h, pebble_price_last,
     * pebble_stored (in his special chests), pebble_top_1_name, pebble_top_1_count and so on.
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
        public boolean give(Player player, int amount, String reason) {
            return false;
        }

        @Override
        public boolean send(UUID player, String name, int amount, String reason) {
            return false;
        }

        @Override
        public double price() {
            return 0;
        }

        @Override
        public double average() {
            return 0;
        }
    }
}
