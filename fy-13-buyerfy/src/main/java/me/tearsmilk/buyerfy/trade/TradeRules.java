package me.tearsmilk.buyerfy.trade;

import me.tearsmilk.buyerfy.roll.PlayerRoll;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** trade.yml: the two parts of trade (ordinary and special goods), their slots, amounts and the prices of a refresh. No server needed. */
public final class TradeRules {

    /** One good of a pool: a price per piece written as min-max, and the categories it belongs to. */
    public static final class Pooled {
        public final String key;
        public final double min;
        public final double max;
        /** -1 = the amount of the part. */
        public final int amount;
        public final List<String> categories;

        public Pooled(String key, double min, double max, int amount, List<String> categories) {
            this.key = key;
            this.min = min;
            this.max = max;
            this.amount = amount;
            this.categories = categories;
        }
    }

    /** A good of one player in this round. */
    public static final class Good {
        public final String key;
        /** Per piece, his own. */
        public final double price;
        public final int amount;
        public final List<String> categories;

        Good(String key, double price, int amount, List<String> categories) {
            this.key = key;
            this.price = price;
            this.amount = amount;
            this.categories = categories;
        }

        /** The category his multipliers look at: the first one, or null. */
        public String category() {
            return categories.isEmpty() ? null : categories.get(0);
        }
    }

    /** Ordinary or special goods. */
    public static final class Part {
        public final String id;
        public long hours;
        public int amount;
        public final List<Integer> slots = new ArrayList<>();
        /** slot -> stages that have to be finished. */
        public final Map<Integer, Integer> locked = new LinkedHashMap<>();
        public final List<Pooled> pool = new ArrayList<>();
        public int pebbles;
        public int amethysts;

        Part(String id) {
            this.id = id;
        }

        /** All places in order: the open ones, then the ones that open with stages. */
        public List<Integer> places() {
            List<Integer> out = new ArrayList<>(slots);
            out.addAll(locked.keySet());
            return out;
        }

        public long period() {
            return Math.max(1, hours) * 3_600_000L;
        }
    }

    public boolean enabled = true;
    public String currency = "";
    public double spread = 15;
    public int unit = 16;
    public double growth = 1.5;
    public final Part ordinary = new Part("ordinary");
    public final Part special = new Part("special");
    /** More volume of a good for gizmos: coins = worth so many coins at his base price, else so many stacks. */
    public boolean coins = true;
    public double volumeCoins = 10000;
    public int volumeStacks = 12;
    public int volumePebbles = 1;
    /** Gizmos a player may spend on volume in one round of the ordinary goods (stages add to it). */
    public int volumeLimit = 16;
    public final List<String> problems = new ArrayList<>();

    /**
     * @param y     trade.yml
     * @param items the plain goods of items.yml, ordinary goods besides those of trade.yml
     * @param known whether the server has an item of this key
     */
    public TradeRules(ConfigurationSection y, List<Pooled> items, Predicate<String> known) {
        enabled = y.getBoolean("enabled", true);
        currency = y.getString("currency", "");
        spread = Math.max(0, Math.min(90, y.getDouble("spread", 15)));
        unit = Math.max(1, y.getInt("unit", 16));
        growth = Math.max(1, y.getDouble("refresh.growth", 1.5));
        coins = !"stacks".equalsIgnoreCase(y.getString("extra-volume.mode", "coins"));
        volumeCoins = Math.max(1, y.getDouble("extra-volume.coins", 10000));
        volumeStacks = Math.max(1, y.getInt("extra-volume.stacks", 12));
        volumePebbles = Math.max(1, y.getInt("extra-volume.pebbles", 1));
        volumeLimit = Math.max(0, y.getInt("extra-volume.limit", 16));
        part(y, ordinary, 6, 16384, new int[] {2, 3, 4, 5, 6}, 1, 49, known);
        part(y, special, 8, 8192, new int[] {30, 31, 32}, 4, 69, known);
        java.util.Set<String> have = new java.util.HashSet<>();
        ordinary.pool.forEach(p -> have.add(p.key));
        for (Pooled p : items) { // the goods of items.yml are ordinary goods too; trade.yml wins for the same key
            if (known.test(p.key) && have.add(p.key)) {
                ordinary.pool.add(p);
            }
        }
        if (ordinary.pool.isEmpty()) {
            problems.add("there are no ordinary goods: neither trade.yml nor items.yml has any the server knows");
        }
    }

    private void part(ConfigurationSection y, Part p, long hours, int amount, int[] slots, int pebbles, int amethysts, Predicate<String> known) {
        ConfigurationSection s = y.getConfigurationSection(p.id);
        p.hours = s == null ? hours : Math.max(1, s.getLong("hours", hours));
        p.amount = s == null ? amount : Math.max(1, s.getInt("amount", amount));
        List<Integer> own = s == null ? Collections.<Integer>emptyList() : s.getIntegerList("slots");
        if (own.isEmpty()) {
            for (int slot : slots) {
                p.slots.add(slot);
            }
        } else {
            p.slots.addAll(own);
        }
        ConfigurationSection l = s == null ? null : s.getConfigurationSection("locked-slots");
        for (String k : l == null ? Collections.<String>emptySet() : l.getKeys(false)) {
            try {
                p.locked.put(Integer.parseInt(k), Math.max(0, l.getInt(k)));
            } catch (NumberFormatException e) {
                problems.add(p.id + ".locked-slots." + k + ": the slot is a number");
            }
        }
        p.pebbles = Math.max(0, y.getInt("refresh." + p.id + ".pebbles", pebbles));
        p.amethysts = Math.max(0, y.getInt("refresh." + p.id + ".amethysts", amethysts));
        ConfigurationSection g = s == null ? null : s.getConfigurationSection("goods");
        for (String key : g == null ? Collections.<String>emptySet() : g.getKeys(false)) {
            String k = key.toUpperCase(Locale.ROOT);
            Object raw = g.get(key);
            double[] price;
            int each = -1;
            List<String> cats = new ArrayList<>();
            if (g.isConfigurationSection(key)) {
                price = price(g.get(key + ".price"));
                each = g.getInt(key + ".amount", -1);
                g.getStringList(key + ".categories").forEach(c -> cats.add(c.toLowerCase(Locale.ROOT)));
            } else {
                price = price(raw);
            }
            if (price == null) {
                problems.add(p.id + ".goods." + key + ": the price is like 5, 1.5 or 2-3.5");
            } else if (known.test(k)) {
                p.pool.add(new Pooled(k, price[0], price[1], each, cats));
            }
        }
    }

    /** "5", "1.5-2.5"; null when it is not a price. */
    static double[] price(Object raw) {
        String text = String.valueOf(raw).trim().replace(',', '.');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,12}(?:\\.\\d{1,9})?)(?:\\s*-\\s*(\\d{1,12}(?:\\.\\d{1,9})?))?").matcher(text);
        if (!m.matches()) {
            return null;
        }
        double low = Double.parseDouble(m.group(1));
        double high = m.group(2) == null ? low : Double.parseDouble(m.group(2));
        return Math.max(low, high) <= 0 ? null : new double[] {Math.min(low, high), Math.max(low, high)};
    }

    /**
     * His goods of one part, as many as there are places, in the order of {@link Part#places()}.
     *
     * @param roll    the UUID his goods come from
     * @param round   the round of the part
     * @param refresh how often he has refreshed it in this round
     */
    public List<Good> goods(Part p, UUID roll, long round, int refresh) {
        String module = "trade." + p.id;
        long turn = round * 1000 + refresh;
        List<Good> out = new ArrayList<>();
        for (Pooled g : PlayerRoll.pick(roll, turn, module, p.pool, p.places().size(), x -> x.key)) {
            out.add(new Good(g.key, PlayerRoll.price(g.min, g.max, spread / 100D, PlayerRoll.seed(roll, turn, module), g.key), g.amount > 0 ? g.amount : p.amount, g.categories));
        }
        return out;
    }

    /** Pieces one purchase of volume adds to this good: worth the coins at his base price, or the stacks. */
    public long volume(Good g) {
        return coins ? (long) Math.ceil(volumeCoins / Math.max(0.0001, g.price) - 1e-9) : (long) volumeStacks * 64;
    }

    /** What the next refresh costs after so many in this round: the base, grown with every one, rounded up. */
    public long cost(int base, int done) {
        return base <= 0 ? 0 : (long) Math.ceil(base * Math.pow(growth, Math.max(0, done)) - 1e-9);
    }
}
