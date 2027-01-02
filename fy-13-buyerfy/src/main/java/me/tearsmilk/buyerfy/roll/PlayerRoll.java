package me.tearsmilk.buyerfy.roll;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.function.Function;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Every player has his own goods and his own prices in each rotation of a section of the buyer, the same again for the
 * same player, rotation and section (also after a restart), and as many of each rarity as everybody else. No Bukkit.
 */
public final class PlayerRoll {

    private PlayerRoll() {}

    /** A string hash that never changes between versions of Java (FNV-1a, 64 bit). */
    static long hash(String text) {
        long h = 0xcbf29ce484222325L;
        for (byte b : (text == null ? "" : text).getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xff;
            h *= 0x100000001b3L;
        }
        return h;
    }

    /** Mixes the bits well (the finaliser of SplitMix64). */
    static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }

    /** The seed of one player, one rotation and one section ("trade", "offers", "black" ...). */
    public static long seed(UUID player, long rotation, String section) {
        long z = mix(player.getMostSignificantBits());
        z = mix(z ^ player.getLeastSignificantBits());
        z = mix(z ^ rotation);
        return mix(z ^ hash(section));
    }

    /** n of the pool, always the same ones for the same seed, in the order they were drawn. All when n is the size or more. */
    public static <T> List<T> pick(List<T> pool, int n, long seed) {
        List<T> all = new ArrayList<>(pool);
        SplittableRandom r = new SplittableRandom(seed);
        int take = Math.max(0, Math.min(n, all.size()));
        for (int i = 0; i < take; i++) { // the first steps of a Fisher-Yates shuffle
            Collections.swap(all, i, i + r.nextInt(all.size() - i));
        }
        return new ArrayList<>(all.subList(0, take));
    }

    /**
     * So many of every tier: the balance of rarities is the same for everybody, only the goods differ.
     *
     * @param counts how many of each tier; a tier without a count gives none
     */
    public static <T> List<T> pickTiers(Map<String, List<T>> tiers, Map<String, Integer> counts, long seed) {
        List<T> out = new ArrayList<>();
        for (Map.Entry<String, List<T>> e : tiers.entrySet()) {
            Integer n = counts.get(e.getKey());
            if (n != null && n > 0) {
                out.addAll(pick(e.getValue(), n, mix(seed ^ hash(e.getKey()))));
            }
        }
        return out;
    }

    /** A number in [-1, 1], more often near 0: the mean of two even ones. */
    private static double near(SplittableRandom r) {
        return r.nextDouble() + r.nextDouble() - 1;
    }

    /**
     * His price of one goods: the base moved by at most spread, mostly by less.
     *
     * @param spread a part of the base, 0.15 = up to 15% more or less
     * @param key    the goods
     */
    public static double price(double base, double spread, long seed, String key) {
        SplittableRandom r = new SplittableRandom(mix(seed ^ hash(key)));
        return base * (1 + near(r) * Math.max(0, Math.min(1, spread)));
    }

    /** For a price written as a range like 1.5-2.5: his base somewhere in it, then the spread. */
    public static double price(double min, double max, double spread, long seed, String key) {
        SplittableRandom r = new SplittableRandom(mix(seed ^ hash(key) ^ 0x5bd1e995L));
        double base = max <= min ? min : min + r.nextDouble() * (max - min);
        return price(base, spread, seed, key);
    }

    // ---------------------------------------------------------------- the same, said with player, rotation and module

    /**
     * count of the pool for this player, rotation and module ("trade", "offers.rare", "black" ...). The order of the pool
     * does not matter: it is sorted by key first, so a reordered file gives the same goods.
     */
    public static <T> List<T> pick(UUID player, long rotation, String module, Collection<T> pool, int count, Function<T, String> key) {
        List<T> sorted = new ArrayList<>(pool);
        sorted.sort(Comparator.comparing(key));
        return pick(sorted, count, seed(player, rotation, module));
    }

    /** His price of an item: base moved by at most spreadPercent (15 = 15%), mostly by less. */
    public static double price(UUID player, long rotation, String module, String item, double base, double spreadPercent) {
        return price(base, spreadPercent / 100D, seed(player, rotation, module), item);
    }

    /** The same, then kept between min and max. */
    public static double price(UUID player, long rotation, String module, String item, double base, double spreadPercent, double min, double max) {
        double p = price(player, rotation, module, item, base, spreadPercent);
        return max >= min ? Math.max(min, Math.min(max, p)) : p;
    }
}
