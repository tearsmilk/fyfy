package me.tearsmilk.buyerfy.stages;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** stages.yml: the stages, their item lists, rewards and the levels of the sale multipliers. Only reads, no server needed. */
public final class StageRules {

    /** At most so many stages fit into the menu. */
    public static final int MOST = 29;

    /** Goods that count for a stage. */
    public static final class Category {
        public final String id;
        public final String text;
        final Set<String> items = new LinkedHashSet<>();

        public Category(String id, String text, Collection<String> items) {
            this.id = id;
            this.text = text;
            items.forEach(i -> this.items.add(i.trim().toUpperCase(Locale.ROOT)));
        }

        /** @param material what was sold, @param key its name in the files of the part where it was sold, may be null */
        public boolean counts(String material, String key) {
            return material != null && items.contains(material.toUpperCase(Locale.ROOT)) || key != null && items.contains(key.toUpperCase(Locale.ROOT));
        }
    }

    /** One part of a reward; several parts in one stage are all given. */
    public static final class Reward {
        public final String text;
        /** "MATERIAL amount" or null. */
        public final String item;
        /** One of these at random, each "MATERIAL amount", with its text for the lore. */
        public final List<String> random = new ArrayList<>();
        public final List<String> randomTexts = new ArrayList<>();
        public double money;
        public long amethysts;
        public String command;
        /** Sale multiplier: level, scope ("" = everything), stacks; level 0 = none. */
        public int level;
        public String scope = "";
        public long stacks;
        public int limit;
        public int trade;
        public int offers;
        public int volume;

        Reward(String text, String item) {
            this.text = text;
            this.item = item;
        }
    }

    public final List<String> problems = new ArrayList<>();
    /** level -> percent. */
    public final Map<Integer, Double> levels = new LinkedHashMap<>();
    public final Map<String, Category> categories = new LinkedHashMap<>();
    public final List<StageBook.Stage> stages = new ArrayList<>();
    public final List<List<Reward>> rewards = new ArrayList<>();
    public boolean enabled = true;

    public StageRules(ConfigurationSection y) {
        if (y == null) {
            enabled = false;
            return;
        }
        enabled = y.getBoolean("enabled", true);
        ConfigurationSection l = y.getConfigurationSection("multiplier-levels");
        if (l != null) {
            for (String k : l.getKeys(false)) {
                try {
                    levels.put(Integer.parseInt(k), l.getDouble(k));
                } catch (NumberFormatException e) {
                    problems.add("stages.yml, multiplier-levels." + k + ": the level is a number");
                }
            }
        }
        ConfigurationSection c = y.getConfigurationSection("categories");
        for (String id : c == null ? java.util.Collections.<String>emptySet() : c.getKeys(false)) {
            categories.put(id.toLowerCase(Locale.ROOT), new Category(id.toLowerCase(Locale.ROOT), c.getString(id + ".text", id), c.getStringList(id + ".items")));
        }
        List<Map<?, ?>> list = y.getMapList("stages");
        for (int i = 0; i < list.size(); i++) {
            if (i >= MOST) {
                problems.add("stages.yml: only " + MOST + " stages fit into the menu, the rest are left out");
                break;
            }
            Map<?, ?> m = list.get(i);
            double sum = number(m.get("sum"));
            String cat = m.get("category") == null ? "" : String.valueOf(m.get("category")).toLowerCase(Locale.ROOT);
            Category category = cat.isEmpty() || cat.equals("any") ? null : categories.get(cat);
            if (sum <= 0) {
                problems.add("stages.yml, stage " + (i + 1) + ": sum must be above 0; the stages end here");
                break;
            }
            if (!cat.isEmpty() && !cat.equals("any") && category == null) {
                problems.add("stages.yml, stage " + (i + 1) + ": there is no category " + cat + ", any goods count");
            }
            stages.add(new StageBook.Stage(sum, category));
            List<Reward> out = new ArrayList<>();
            Object rs = m.get("rewards");
            for (Object o : rs instanceof List ? (List<?>) rs : java.util.Collections.emptyList()) {
                if (o instanceof Map) {
                    out.add(reward((Map<?, ?>) o, i + 1));
                }
            }
            rewards.add(out);
        }
    }

    private Reward reward(Map<?, ?> m, int stage) {
        Reward r = new Reward(m.get("text") == null ? "" : String.valueOf(m.get("text")), m.get("item") == null ? null : String.valueOf(m.get("item")));
        Object random = m.get("random");
        if (random instanceof List) {
            for (Object o : (List<?>) random) {
                if (o instanceof Map) {
                    Map<?, ?> x = (Map<?, ?>) o;
                    r.random.add(String.valueOf(x.get("item")));
                    r.randomTexts.add(x.get("text") == null ? String.valueOf(x.get("item")) : String.valueOf(x.get("text")));
                } else {
                    r.random.add(String.valueOf(o));
                    r.randomTexts.add(String.valueOf(o));
                }
            }
        }
        r.money = number(m.get("money"));
        r.amethysts = (long) number(m.get("amethysts"));
        r.command = m.get("command") == null ? null : String.valueOf(m.get("command"));
        Object x = m.get("multiplier");
        if (x instanceof Map) {
            Map<?, ?> mm = (Map<?, ?>) x;
            r.level = (int) number(mm.get("level"));
            r.stacks = (long) number(mm.get("stacks"));
            r.scope = mm.get("scope") == null || String.valueOf(mm.get("scope")).equalsIgnoreCase("all") ? "" : String.valueOf(mm.get("scope")).toLowerCase(Locale.ROOT);
            if (r.level <= 0 || r.stacks <= 0 || !levels.containsKey(r.level)) {
                problems.add("stages.yml, stage " + stage + ": multiplier needs a level of multiplier-levels and stacks above 0");
                r.level = 0;
            }
        }
        r.limit = (int) number(m.get("limit"));
        r.trade = (int) number(m.get("trade-slot"));
        r.offers = (int) number(m.get("offer-slot"));
        r.volume = (int) number(m.get("volume-limit"));
        return r;
    }

    private static double number(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }

    public double percent(int level) {
        return levels.getOrDefault(level, 0D);
    }

    /** The places of the stages in the menu: a snake from the top left. */
    public static int slot(int stage) {
        if (stage < 9) {
            return 9 + stage;
        }
        if (stage == 9) {
            return 26;
        }
        if (stage < 19) {
            return 35 - (stage - 10);
        }
        if (stage == 19) {
            return 36;
        }
        return 45 + (stage - 20);
    }
}
