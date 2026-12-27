package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.roll.PlayerRoll;
import me.tearsmilk.buyerfy.sell.Catalog;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** offers.yml: the kinds of goods and what may come. Never changes. */
public final class OfferRules {

    /** Something that may come up. */
    public static final class Item {
        /** The material, large letters. */
        public final String key;
        /** What one costs on average. */
        public final double base;

        Item(String key, double base) {
            this.key = key;
            this.base = base;
        }
    }

    /** A kind of goods, all of them equally rare. */
    public static final class Tier {
        public final String id;
        /** Like #C9D1DB. */
        public final String color;
        /** How many of one item each player can sell in one round. */
        public final int limit;
        /** How many a right click sells, below 2 = there is none. */
        public final int bulk;
        /** How many different items everybody has. */
        public final int count;
        /** No price of this kind is outside of these. */
        public final double min;
        public final double max;
        public final List<Item> items;

        Tier(String id, String color, int limit, int bulk, int count, double min, double max, List<Item> items) {
            this.id = id;
            this.color = color;
            this.limit = limit;
            this.bulk = bulk;
            this.count = count;
            this.min = min;
            this.max = max;
            List<Item> sorted = new ArrayList<>(items); // so that another order in the file does not change the goods
            sorted.sort(Comparator.comparing(i -> i.key));
            this.items = Collections.unmodifiableList(sorted);
        }
    }

    /** What a player can sell in a round, and his price for one. */
    public static final class Good {
        public final String key;
        public final Tier tier;
        public final double price;

        Good(String key, Tier tier, double price) {
            this.key = key;
            this.tier = tier;
            this.price = price;
        }
    }

    public final boolean enabled;
    public final long period;
    /** Percent. */
    public final double spread;
    public final Map<String, Tier> tiers;

    private OfferRules(boolean enabled, long period, double spread, Map<String, Tier> tiers) {
        this.enabled = enabled;
        this.period = period;
        this.spread = spread;
        this.tiers = Collections.unmodifiableMap(tiers);
    }

    /**
     * @param exists   whether this version of the game has the material
     * @param problems gets what makes no sense; the rest works
     */
    public static OfferRules read(ConfigurationSection y, Predicate<String> exists, List<String> problems) {
        double hours = number(y, "hours", 12, 0.01, 24 * 365, problems);
        double spread = number(y, "spread", 15, 0, 90, problems);
        Map<String, Tier> tiers = new LinkedHashMap<>();
        ConfigurationSection all = y.getConfigurationSection("tiers");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null || !id.matches("[a-z0-9_-]+")) {
                problems.add("tiers, " + id + ": it has no settings, or its name is not in small letters");
                continue;
            }
            String color = s.getString("color", "#C9D1DB");
            if (!color.matches("#[0-9A-Fa-f]{6}")) {
                problems.add("tiers, " + id + ": \"" + color + "\" is not a colour like \"#C9D1DB\" in quotes");
                color = "#C9D1DB";
            }
            double[] range = Catalog.price(String.valueOf(s.get("price", "1-1000000")));
            if (range == null) {
                problems.add("tiers, " + id + ": \"" + s.get("price") + "\" is not a price like 150-250");
                range = new double[] {1, 1_000_000};
            }
            tiers.put(id, new Tier(id, color, Math.max(1, s.getInt("limit", 64)), s.getInt("bulk", 0), Math.max(0, s.getInt("count", 1)), range[0], range[1],
                    items(s.getConfigurationSection("goods"), "tiers, " + id + ", ", range, tiers, exists, problems)));
        }
        return new OfferRules(y.getBoolean("enabled", true), Math.round(hours * 3_600_000), spread, tiers);
    }

    private static double number(ConfigurationSection y, String key, double usual, double least, double most, List<String> problems) {
        double n = y.getDouble(key, y.contains(key) ? Double.NaN : usual);
        if (n >= least && n <= most) {
            return n;
        }
        problems.add(key + ": " + y.get(key) + " is not possible, " + usual + " is used");
        return usual;
    }

    private static List<Item> items(ConfigurationSection goods, String where, double[] range, Map<String, Tier> before, Predicate<String> exists, List<String> problems) {
        List<Item> items = new ArrayList<>();
        for (String name : goods == null ? Collections.<String>emptySet() : goods.getKeys(false)) {
            String key = name.toUpperCase(Locale.ROOT);
            double base = goods.getDouble(name, -1);
            if (base < range[0] || base > range[1]) {
                problems.add(where + name + ": the price \"" + goods.get(name) + "\" is not between " + range[0] + " and " + range[1]);
            } else if (!key.matches("[A-Z0-9_]+(-[A-Z_]+)?") || !exists.test(key)) {
                problems.add(where + name + ": this version of the game has no such item");
            } else if (before.values().stream().anyMatch(t -> t.items.stream().anyMatch(i -> i.key.equals(key)))) {
                problems.add(where + name + ": it is in another kind already");
            } else {
                items.add(new Item(key, base));
            }
        }
        return items;
    }

    /**
     * What this player can sell in this round. Always the same answer, and as much of every kind as everybody else.
     *
     * @param more he has earned so many places more: they come last, of the first kind, and move nothing else
     */
    public List<Good> goods(UUID player, long round, int more) {
        List<Good> out = new ArrayList<>();
        for (Tier t : tiers.values()) {
            out.addAll(goods(player, round, t, t.count));
        }
        if (more > 0 && !tiers.isEmpty()) {
            Tier first = tiers.values().iterator().next();
            List<Good> all = goods(player, round, first, first.count + more);
            out.addAll(all.subList(Math.min(first.count, all.size()), all.size()));
        }
        return out;
    }

    private List<Good> goods(UUID player, long round, Tier t, int count) {
        List<Good> out = new ArrayList<>();
        if (count > 0) {
            long seed = PlayerRoll.seed(player, round, "offers." + t.id);
            for (Item i : PlayerRoll.pick(t.items, count, seed)) {
                double price = PlayerRoll.price(i.base, spread / 100, seed, i.key);
                out.add(new Good(i.key, t, Math.max(t.min, Math.min(t.max, price))));
            }
        }
        return out;
    }

    /** Whole coins, never nothing. */
    public static double sum(double price, int amount, double multiplier) {
        return Math.max(1, Math.round(price * amount * multiplier));
    }
}
