package me.tearsmilk.buyerfy.multipliers;

import me.tearsmilk.buyerfy.roll.PlayerRoll;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** multipliers.yml: the categories with their goods, and what the shop sells. Never changes. */
public final class MultiplierRules {

    /** The category of all goods the buyer has, now and later. */
    public static final String ALL = "all";

    public static final class Category {
        public final String id;
        public final String icon;
        /** -1 = not in the menu. */
        public final int slot;
        /** Keys as in {@link me.tearsmilk.buyerfy.till.Goods#item}, in the order of the file; empty for {@link #ALL}. */
        public final Set<String> goods;
        final double weight;

        Category(String id, String icon, int slot, Set<String> goods, double weight) {
            this.id = id;
            this.icon = icon;
            this.slot = slot;
            this.goods = Collections.unmodifiableSet(goods);
            this.weight = weight;
        }
    }

    /** What somebody gets for his payment. */
    public static final class Lot {
        public final String category;
        public final int level;
        public final int stacks;

        Lot(String category, int level, int stacks) {
            this.category = category;
            this.level = level;
            this.stacks = stacks;
        }

        @Override
        public String toString() {
            return category + " " + level + " x" + stacks;
        }
    }

    /** One line of a table: how often, and what. */
    private static final class Chance {
        final double weight;
        final int level;
        final int least;
        final int most;

        Chance(double weight, int level, int least, int most) {
            this.weight = weight;
            this.level = level;
            this.least = least;
            this.most = most;
        }
    }

    public final boolean enabled;
    public final DayOfWeek day;
    public final LocalTime time;
    public final Map<String, Category> categories;
    /** By the kind: what one costs, 0 = it is not sold. */
    private final Map<String, Integer> prices = new HashMap<>();
    private final Map<String, List<Chance>> chances = new HashMap<>();
    /** "day" and "week": what is sold of a category, "" = of the others. */
    private final Map<String, Map<String, Lot>> fixed = new HashMap<>();
    /** The key of goods -> the categories it is in. */
    private final Map<String, List<String>> of = new HashMap<>();

    private MultiplierRules(boolean enabled, DayOfWeek day, LocalTime time, Map<String, Category> categories) {
        this.enabled = enabled;
        this.day = day;
        this.time = time;
        this.categories = Collections.unmodifiableMap(categories);
        categories.values().forEach(c -> c.goods.forEach(g -> of.computeIfAbsent(g, k -> new ArrayList<>()).add(c.id)));
    }

    /**
     * @param exists   whether this version of the game has the goods
     * @param problems gets what makes no sense; the rest works
     */
    public static MultiplierRules read(ConfigurationSection y, Predicate<String> exists, List<String> problems) {
        DayOfWeek day = DayOfWeek.MONDAY;
        LocalTime time = LocalTime.MIDNIGHT;
        try {
            day = DayOfWeek.valueOf(y.getString("week.day", "MONDAY").trim().toUpperCase(Locale.ROOT));
            time = LocalTime.parse(y.getString("week.time", "00:00").trim());
        } catch (IllegalArgumentException | DateTimeException e) {
            problems.add("week: day has to be one like MONDAY and time one like \"00:00\" in quotes");
        }
        Map<String, Category> categories = new LinkedHashMap<>();
        ConfigurationSection all = y.getConfigurationSection("categories");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null || !id.matches("[a-z0-9_-]+")) {
                problems.add("categories, " + id + ": it has no settings, or its name is not in small letters");
                continue;
            }
            Set<String> goods = new LinkedHashSet<>();
            for (String line : s.getStringList("goods")) {
                for (String name : line.trim().toUpperCase(Locale.ROOT).split("[\\s,]+")) {
                    if (!name.isEmpty() && !(name.matches("[A-Z0-9_]+(-[A-Z_]+)?") && exists.test(name))) {
                        problems.add("categories, " + id + ", " + name + ": this version of the game has no such item");
                    } else if (!name.isEmpty()) {
                        goods.add(name);
                    }
                }
            }
            if (id.equals(ALL) != goods.isEmpty()) {
                problems.add("categories, " + id + (goods.isEmpty() ? ": it has no goods" : ": it has all goods by itself, the list is not used"));
                if (goods.isEmpty()) {
                    continue;
                }
                goods.clear();
            }
            categories.put(id, new Category(id, s.getString("icon", "PAPER"), s.getInt("slot", -1), goods, Math.max(0, s.getDouble("weight", 1))));
        }
        MultiplierRules r = new MultiplierRules(y.getBoolean("enabled", true) && !categories.isEmpty(), day, time, categories);
        for (String kind : new String[] {"random", "mega", "day", "week"}) {
            ConfigurationSection s = y.getConfigurationSection("shop." + kind);
            int price = s == null ? 0 : s.getInt("price", 0);
            if (s != null && kind.length() > 3 && !kind.equals("week")) {
                List<Chance> table = new ArrayList<>();
                for (Map<?, ?> m : s.getMapList("chances")) {
                    Chance c = chance(m, problems, "shop, " + kind);
                    if (c != null) {
                        table.add(c);
                    }
                }
                r.chances.put(kind, table);
                price = table.isEmpty() ? 0 : price;
            } else if (s != null) {
                Map<String, Lot> lots = new HashMap<>();
                lots.put("", new Lot("", level(s.getInt("level", 1)), Math.max(1, s.getInt("stacks", 100))));
                ConfigurationSection own = s.getConfigurationSection("categories");
                for (String id : own == null ? Collections.<String>emptySet() : own.getKeys(false)) {
                    if (categories.containsKey(id)) {
                        lots.put(id, new Lot(id, level(own.getInt(id + ".level", s.getInt("level", 1))), Math.max(1, own.getInt(id + ".stacks", s.getInt("stacks", 100)))));
                    } else {
                        problems.add("shop, " + kind + ", " + id + ": there is no such category");
                    }
                }
                r.fixed.put(kind, lots);
            }
            r.prices.put(kind, Math.max(0, price));
        }
        return r;
    }

    private static int level(int n) {
        return Math.max(1, Math.min(3, n));
    }

    private static Chance chance(Map<?, ?> m, List<String> problems, String where) {
        String stacks = String.valueOf(m.get("stacks")).trim();
        String weight = String.valueOf(m.get("weight"));
        String level = String.valueOf(m.get("level"));
        if (!stacks.matches("\\d{1,6}(-\\d{1,6})?") || !level.matches("[123]") || !weight.matches("\\d{1,6}(\\.\\d{1,3})?")) {
            problems.add(where + ": " + m + " is not a line like {weight: 70, level: 1, stacks: 20-60}");
            return null;
        }
        String[] n = stacks.split("-");
        int a = Math.max(1, Integer.parseInt(n[0]));
        int b = Math.max(1, Integer.parseInt(n[n.length - 1]));
        return new Chance(Double.parseDouble(weight), Integer.parseInt(level), Math.min(a, b), Math.max(a, b));
    }

    /** In pebbles, 0 = it is not sold. @param kind random, day, week, mega */
    public int price(String kind) {
        return enabled ? prices.getOrDefault(kind, 0) : 0;
    }

    /** The categories of these goods, without {@link #ALL}. */
    public List<String> of(String key) {
        return of.getOrDefault(key.toUpperCase(Locale.ROOT), Collections.emptyList());
    }

    /** For "random" and "mega": what it becomes, by chance. */
    public Lot draw(String kind, Random random) {
        Category c = weighted(new ArrayList<>(categories.values()), random.nextDouble());
        List<Chance> table = chances.get(kind);
        double all = table.stream().mapToDouble(x -> x.weight).sum();
        double at = random.nextDouble() * all;
        Chance hit = table.get(table.size() - 1);
        for (Chance x : table) {
            if (at < x.weight) {
                hit = x;
                break;
            }
            at -= x.weight;
        }
        return new Lot(c.id, hit.level, hit.least + random.nextInt(hit.most - hit.least + 1));
    }

    private static Category weighted(List<Category> all, double lot) {
        double at = lot * all.stream().mapToDouble(c -> c.weight).sum();
        for (Category c : all) {
            if (at < c.weight) {
                return c;
            }
            at -= c.weight;
        }
        return all.get(all.size() - 1);
    }

    /** For "day" and "week": what this player is offered in this period. Always the same answer. */
    public Lot offer(String kind, UUID player, long period) {
        List<Category> all = new ArrayList<>(categories.values());
        all.removeIf(c -> c.weight <= 0);
        all.sort((a, b) -> a.id.compareTo(b.id)); // another order in the file changes nothing
        if (all.isEmpty()) {
            all.addAll(categories.values());
        }
        long seed = PlayerRoll.seed(player, period, "multipliers." + kind);
        Category c = PlayerRoll.pick(all, 1, seed).get(0);
        Map<String, Lot> lots = fixed.get(kind);
        Lot l = lots.getOrDefault(c.id, lots.get(""));
        return new Lot(c.id, l.level, l.stacks);
    }
}
