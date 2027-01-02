package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Rules;
import me.tearsmilk.buyerfy.core.WeekClock;
import me.tearsmilk.buyerfy.hook.Hooks;
import me.tearsmilk.buyerfy.util.Values;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Reads items.yml, season.yml and the numbers of config.yml. Everything it cannot use is said in {@link #problems}. */
public final class Catalog {

    /** A section of the menu. */
    public static final class Category {
        public final String id;
        public final String icon;
        /** Empty = from the language file. */
        public final String name;

        public Category(String id, String icon, String name) {
            this.id = id;
            this.icon = icon;
            this.name = name;
        }
    }

    public final List<String> problems = new ArrayList<>();
    public final Rules rules = new Rules();
    public final Map<String, Double> multipliers = new LinkedHashMap<>();
    public final Map<String, Category> categories = new LinkedHashMap<>();
    public final List<Goods> goods = new ArrayList<>();
    /** Null when season.yml could not be read. */
    public List<Goods> season;
    /** Goods for a newer version of the game. */
    public int unknown;

    /**
     * @param season null when the file has a mistake
     * @param saved  the saved item with this key, or null
     */
    public Catalog(ConfigurationSection config, ConfigurationSection items, ConfigurationSection season, Function<String, ItemStack> saved) {
        config(new Values(config), config);
        ConfigurationSection c = items.getConfigurationSection("categories");
        if (c != null) {
            for (String id : c.getKeys(false)) {
                categories.put(id, new Category(id, c.getString(id + ".icon", "CHEST"), c.getString(id + ".name", "")));
            }
        }
        list(items, "items.yml", false, goods, saved);
        for (Goods g : goods) {
            categories.computeIfAbsent(g.category, id -> new Category(id, "CHEST", ""));
        }
        categories.keySet().removeIf(id -> goods.stream().noneMatch(g -> g.category.equals(id)));
        if (season != null) {
            season(new Values(season), season);
            this.season = new ArrayList<>();
            list(season, "season.yml", true, this.season, saved);
        }
    }

    private void take(Values v, String file) {
        v.problems().forEach(p -> problems.add(file + ", " + p));
    }

    /** A number that makes sense here. */
    private double in(Values v, String key, double def, double min, double max) {
        double value = v.number(key, def);
        if (value < min || value > max) {
            v.bad(key, value, "is not between " + text(min) + " and " + text(max) + ", " + text(def) + " is used");
            return def;
        }
        return value;
    }

    private static String text(double n) {
        return n == Math.rint(n) ? String.valueOf((long) n) : String.valueOf(n);
    }

    private void config(Values v, ConfigurationSection y) {
        rules.rotationMinutes = (int) in(v, "rotation.minutes", 60, 0, 525600);
        rules.rotationItems = (int) in(v, "rotation.items", 0, 0, 100000);
        rules.hot = v.flag("hot.enabled", true);
        rules.hotMinutes = (int) in(v, "hot.minutes", 60, 1, 525600);
        rules.hotBonus = in(v, "hot.bonus", 50, 0, 10000);
        rules.demand = v.flag("demand.enabled", true);
        rules.demandDrop = in(v, "demand.drop", 0.5, 0, 100);
        rules.demandPerStack = !"item".equalsIgnoreCase(y.getString("demand.per", "stack"));
        rules.demandFloor = in(v, "demand.floor", 60, 0, 100);
        rules.demandRecovery = in(v, "demand.recovery", 1, 0, 100);
        rules.limitRotation = (int) in(v, "limits.rotation", 1728, 0, Integer.MAX_VALUE);
        rules.limitDay = (int) in(v, "limits.day", 0, 0, Integer.MAX_VALUE);
        rules.boostersMultiply = v.flag("boosters.multiply", true);
        rules.zone = zone(v, "time-zone", y.getString("time-zone", ""));
        ConfigurationSection m = y.getConfigurationSection("multipliers");
        if (m != null) {
            for (String name : m.getKeys(false)) {
                double value = in(v, "multipliers." + name, 1, 0.01, 1000);
                multipliers.put(name, value);
            }
        }
        take(v, "config.yml");
    }

    private ZoneId zone(Values v, String key, String name) {
        if (name == null || name.trim().isEmpty()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(name.trim());
        } catch (DateTimeException e) {
            v.bad(key, name, "is not a time zone like Europe/Moscow, the one of the server is used");
            return ZoneId.systemDefault();
        }
    }

    private void season(Values v, ConfigurationSection y) {
        rules.season = v.flag("enabled", true);
        DayOfWeek day = v.constant(DayOfWeek.class, "day", DayOfWeek.MONDAY);
        LocalTime time = LocalTime.MIDNIGHT;
        Object raw = y.get("time");
        try {
            if (raw instanceof Number) { // 18:30 without quotes is a number for YAML: 18 * 60 + 30
                time = LocalTime.of(((Number) raw).intValue() / 60, ((Number) raw).intValue() % 60);
            } else if (raw != null) {
                String[] t = String.valueOf(raw).trim().split(":");
                time = LocalTime.of(Integer.parseInt(t[0]), t.length > 1 ? Integer.parseInt(t[1]) : 0);
            }
        } catch (NumberFormatException | DateTimeException e) {
            v.bad("time", raw, "is not a time like \"18:00\", midnight is used");
        }
        rules.week = new WeekClock(day, time, y.getString("zone", "").trim().isEmpty() ? rules.zone : zone(v, "zone", y.getString("zone")));
        rules.seasonCount = (int) in(v, "count", 7, 1, 1000);
        rules.seasonFactor = in(v, "factor", 1.2, 0.01, 1000);
        rules.seasonLimit = (int) in(v, "limit", 0, 0, Integer.MAX_VALUE);
        rules.perGroup = (int) in(v, "max-per-group", 2, 0, 1000);
        rules.noRepeat = v.flag("no-repeat", true);
        rules.seed = y.getString("seed", "");
        for (Map.Entry<String, Double> e : v.shares("groups").entrySet()) {
            rules.groups.put(e.getKey(), e.getValue().intValue());
        }
        take(v, "season.yml");
    }

    private void list(ConfigurationSection y, String file, boolean season, List<Goods> out, Function<String, ItemStack> saved) {
        ConfigurationSection s = y.getConfigurationSection("items");
        if (s == null) {
            problems.add(file + ": there is no list \"items\"");
            return;
        }
        for (String key : s.getKeys(false)) {
            ConfigurationSection one = s.getConfigurationSection(key);
            if (one == null) { // COAL: 1.5-2
                one = s.createSection("\u0000" + key);
                one.set("price", s.get(key));
            }
            Goods g = goods(key, one, file + ", " + key, season, saved);
            if (g != null) {
                out.add(g);
            }
        }
    }

    private Goods goods(String key, ConfigurationSection y, String where, boolean season, Function<String, ItemStack> saved) {
        if (!key.matches("[A-Za-z0-9_-]+")) {
            problems.add(where + ": a name is made of latin letters, digits, _ and -");
            return null;
        }
        double[] price = price(y.get("price"));
        if (price == null) {
            problems.add(where + ": the price \"" + y.get("price") + "\" is not like 5, 1.5 or 2-3.5, the item is not bought");
            return null;
        }
        String item = y.getString("item", key).trim();
        Goods.Match match = Goods.Match.PLAIN;
        int stack = 64;
        if (Hooks.isCustomRef(item)) {
            match = Goods.Match.ID;
        } else if (item.toLowerCase(Locale.ROOT).startsWith("saved:")) {
            ItemStack is = saved.apply(item.substring(6));
            if (is == null) {
                problems.add(where + ": there is no readable item \"" + item.substring(6) + "\" in saved.yml, it is not bought");
                return null;
            }
            stack = is.getMaxStackSize();
            String how = y.getString("match", "exact").trim().toUpperCase(Locale.ROOT);
            if (!how.equals("EXACT") && !how.equals("NAME") && !how.equals("MATERIAL")) {
                problems.add(where + ": match is exact, name or material, not \"" + how.toLowerCase(Locale.ROOT) + "\"; exact is used");
                how = "EXACT";
            }
            match = Goods.Match.valueOf(how);
        } else {
            Material m = Material.matchMaterial(item);
            if (m == null || !m.isItem() || m.isAir()) {
                unknown++; // a newer game may know it
                return null;
            }
            item = m.name();
            stack = m.getMaxStackSize();
        }
        Values v = new Values(y);
        int limit = (int) in(v, "limit", -1, -1, Integer.MAX_VALUE);
        int day = (int) in(v, "day-limit", -1, -1, Integer.MAX_VALUE);
        double weight = in(v, "weight", 10, 0, 1e6);
        double factor = in(v, "factor", 0, 0, 1000);
        boolean always = v.flag(season ? "must" : "always", false);
        v.problems().forEach(p -> problems.add(where + ", " + p));
        return new Goods(key, item, match, price[0], price[1], y.getString(season ? "group" : "category", "other").replace('|', ' '), limit, day,
                currency(pay(y, where)), weight, always, factor, stack, y.getString("icon", "").replace('|', ' '));
    }

    /** pay: money | pebbles, a short way to say the currency; currency wins when both are there. */
    private String pay(ConfigurationSection y, String where) {
        String currency = y.getString("currency", "");
        String pay = y.getString("pay", "").trim().toLowerCase(Locale.ROOT);
        if (!currency.trim().isEmpty() || pay.isEmpty() || pay.equals("money")) {
            return currency;
        }
        if (pay.equals("pebbles")) {
            return "pebbles";
        }
        problems.add(where + ": pay is money or pebbles, not \"" + pay + "\"; money is used");
        return currency;
    }

    private static String currency(String text) {
        String c = text.trim().toLowerCase(Locale.ROOT).replace('|', ' ');
        return c.equals("default") ? "" : c;
    }

    /** "5", "1.5-2.5"; null when it is not a price. */
    public static double[] price(Object raw) {
        String text = String.valueOf(raw).trim().replace(',', '.');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,12}(?:\\.\\d{1,9})?)(?:\\s*-\\s*(\\d{1,12}(?:\\.\\d{1,9})?))?").matcher(text);
        if (!m.matches()) {
            return null;
        }
        double low = Double.parseDouble(m.group(1));
        double high = m.group(2) == null ? low : Double.parseDouble(m.group(2));
        return Math.max(low, high) <= 0 ? null : new double[] {Math.min(low, high), Math.max(low, high)};
    }
}
