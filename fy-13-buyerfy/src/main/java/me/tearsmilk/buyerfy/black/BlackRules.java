package me.tearsmilk.buyerfy.black;

import me.tearsmilk.buyerfy.roll.PlayerRoll;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;

/** black.yml: what may come, and how the price falls. Never changes. */
public final class BlackRules {

    /** So many pieces are what a price is for. */
    public static final int STACK = 64;

    /** Goods of about the same worth: everybody has equally many of them. */
    static final class Group {
        final String id;
        final int count;
        /** Price of 64 by the name of the goods, in the order of the names. */
        final Map<String, Double> goods;

        Group(String id, int count, Map<String, Double> goods) {
            this.id = id;
            this.count = count;
            this.goods = goods;
        }
    }

    public static final class Category {
        public final String id;
        public final String icon;
        final List<Group> groups;

        Category(String id, String icon, List<Group> groups) {
            this.id = id;
            this.icon = icon;
            this.groups = groups;
        }
    }

    /** What a player can sell this week. */
    public static final class Good {
        /** See {@link me.tearsmilk.buyerfy.till.Goods#item}. */
        public final String key;
        /** What 64 cost while he has not sold any. */
        public final double base;

        Good(String key, double base) {
            this.key = key;
            this.base = base;
        }
    }

    public final boolean enabled;
    public final DayOfWeek day;
    public final LocalTime time;
    /** Percent. */
    public final double spread;
    /** So many stacks at the full price, and it is half of it. 0 = it never falls. */
    public final double half;
    /** Part of the full price. */
    public final double floor;
    public final List<Category> categories;

    private BlackRules(boolean enabled, DayOfWeek day, LocalTime time, double spread, double half, double floor, List<Category> categories) {
        this.enabled = enabled;
        this.day = day;
        this.time = time;
        this.spread = spread;
        this.half = half;
        this.floor = floor;
        this.categories = Collections.unmodifiableList(categories);
    }

    /**
     * @param exists   whether this version of the game has the goods
     * @param problems gets what makes no sense; the rest works
     */
    public static BlackRules read(ConfigurationSection y, Predicate<String> exists, List<String> problems) {
        DayOfWeek day = DayOfWeek.MONDAY;
        try {
            day = DayOfWeek.valueOf(y.getString("day", "MONDAY").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("day: \"" + y.get("day") + "\" is not a day like MONDAY, that one is used");
        }
        LocalTime time = LocalTime.MIDNIGHT;
        try {
            time = LocalTime.parse(y.getString("time", "00:00").trim());
        } catch (DateTimeException e) {
            problems.add("time: \"" + y.get("time") + "\" is not a time like \"00:00\" in quotes, that one is used");
        }
        double spread = number(y, "spread", 15, 90, problems);
        double half = number(y, "half", 40, 1_000_000, problems);
        double floor = number(y, "floor", 35, 100, problems);
        List<Category> categories = new ArrayList<>();
        Set<String> all = new HashSet<>();
        ConfigurationSection list = y.getConfigurationSection("categories");
        for (String id : list == null ? Collections.<String>emptySet() : list.getKeys(false)) {
            ConfigurationSection s = list.getConfigurationSection(id);
            List<Group> groups = new ArrayList<>();
            ConfigurationSection g = s == null ? null : s.getConfigurationSection("groups");
            for (String name : g == null ? Collections.<String>emptySet() : g.getKeys(false)) {
                String where = "categories, " + id + ", " + name;
                groups.add(new Group(name, Math.max(0, g.getInt(name + ".count", 5)), goods(g.getConfigurationSection(name + ".goods"), where, exists, all, problems)));
            }
            if (groups.isEmpty()) {
                problems.add("categories, " + id + ": it has no groups");
            } else {
                categories.add(new Category(id, s.getString("icon", "CHEST"), groups));
            }
        }
        return new BlackRules(y.getBoolean("enabled", true) && !categories.isEmpty(), day, time, spread, half, floor / 100, categories);
    }

    private static double number(ConfigurationSection y, String key, double usual, double most, List<String> problems) {
        double n = y.getDouble(key, y.contains(key) ? Double.NaN : usual);
        if (n >= 0 && n <= most) {
            return n;
        }
        problems.add(key + ": " + y.get(key) + " is not possible, " + usual + " is used");
        return usual;
    }

    private static Map<String, Double> goods(ConfigurationSection y, String where, Predicate<String> exists, Set<String> all, List<String> problems) {
        Map<String, Double> out = new TreeMap<>(); // another order in the file changes nothing
        for (String name : y == null ? Collections.<String>emptySet() : y.getKeys(false)) {
            String key = name.toUpperCase(Locale.ROOT);
            double price = y.getDouble(name, -1);
            if (!(price > 0) || price > 1e9) {
                problems.add(where + ", " + name + ": \"" + y.get(name) + "\" is not a price");
            } else if (!key.matches("[A-Z0-9_]+(-[A-Z_]+)?") || !exists.test(key)) {
                problems.add(where + ", " + name + ": this version of the game has no such item");
            } else if (!all.add(key)) { // what he has earned on it is known by its name
                problems.add(where + ", " + name + ": it is there already");
            } else {
                out.put(key, price);
            }
        }
        return out;
    }

    /** What this player can sell in this round. Always the same answer. */
    public List<Good> goods(UUID player, long round, Category c) {
        List<Good> out = new ArrayList<>();
        for (Group g : c.groups) {
            long seed = PlayerRoll.seed(player, round, "black." + c.id + "." + g.id);
            for (String key : PlayerRoll.pick(new ArrayList<>(g.goods.keySet()), g.count, seed)) {
                out.add(new Good(key, PlayerRoll.price(g.goods.get(key), spread / 100, seed, key)));
            }
        }
        return out;
    }

    Set<String> keys() {
        Set<String> out = new LinkedHashSet<>();
        categories.forEach(c -> c.groups.forEach(g -> out.addAll(g.goods.keySet())));
        return out;
    }

    /** The same, by the name. Null when he does not have it. */
    public Good good(UUID player, long round, String key) {
        for (Category c : categories) {
            for (Good g : goods(player, round, c)) {
                if (g.key.equals(key)) {
                    return g;
                }
            }
        }
        return null;
    }

    /** Which part of the full price he gets for the next piece. */
    public double part(Good g, double earned) {
        return half <= 0 ? 1 : Math.max(floor, 1 / (1 + earned / (g.base * half)));
    }

    /**
     * Whole coins for some pieces. The price falls with every single one, so it makes no difference whether he sells them
     * at once or one after the other.
     *
     * @param earned     what he has earned on it this week
     * @param multiplier of the player
     */
    public double sum(Good g, double earned, long amount, double multiplier) {
        double full = g.base / STACK * amount * multiplier;
        return Math.floor(falling(g.base * half, earned, full) + 1e-6);
    }

    /**
     * Of a coin at the full price he gets 1 / (1 + e / k), where e is what he has earned until then. So e + e^2 / 2k grows
     * by the full price, until the lowest price is reached.
     */
    private double falling(double k, double earned, double full) {
        if (k <= 0) {
            return full;
        }
        double end = floor <= 0 ? Double.MAX_VALUE : k * (1 / floor - 1);
        if (earned >= end) {
            return full * floor;
        }
        double before = earned + earned * earned / (2 * k);
        double most = floor <= 0 ? Double.MAX_VALUE : end + end * end / (2 * k) - before;
        if (full > most) {
            return end - earned + (full - most) * floor;
        }
        return k * (Math.sqrt(1 + 2 * (before + full) / k) - 1) - earned;
    }

    Category category(int i) {
        return categories.get(Math.floorMod(i, categories.size()));
    }
}
