package me.tearsmilk.volcanofy.util;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads one block of settings. A wrong value is reported with its place and replaced by the
 * default, so reading never throws. {@link #finish()} reports keys nobody asked for (typos).
 */
public final class Params {

    private final ConfigurationSection from;
    private final Problems problems;
    /** For example "volcanoes.yml, caldera, mountain". */
    public final String where;
    private final Set<String> known = new TreeSet<>();

    public Params(ConfigurationSection from, String where, Problems problems) {
        this.from = from == null ? new MemoryConfiguration() : from;
        this.where = where;
        this.problems = problems;
    }

    public static ConfigurationSection section(Map<?, ?> map) {
        return new MemoryConfiguration().createSection("m", map);
    }

    public Problems problems() {
        return problems;
    }

    public ConfigurationSection raw() {
        return from;
    }

    public void problem(String text) {
        problems.add(where, text);
    }

    private Object take(String key) {
        known.add(key);
        return from.get(key);
    }

    public boolean has(String key) {
        known.add(key);
        return from.contains(key);
    }

    /** Mark a key as read by somebody else. */
    public ConfigurationSection leave(String key) {
        known.add(key);
        return from.getConfigurationSection(key);
    }

    public double number(String key, double def, double min, double max) {
        Object v = take(key);
        if (v == null) {
            return def;
        }
        double d;
        try {
            d = v instanceof Number ? ((Number) v).doubleValue() : Double.parseDouble(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            d = Double.NaN;
        }
        if (Double.isNaN(d)) {
            problem("'" + key + "' must be a number, found '" + v + "', using " + def);
            return def;
        }
        if (d < min || d > max) {
            double fixed = Math.max(min, Math.min(max, d));
            problem("'" + key + "' must be between " + min + " and " + max + ", found " + v + ", using " + fixed);
            return fixed;
        }
        return d;
    }

    public int integer(String key, int def, int min, int max) {
        return (int) Math.round(number(key, def, min, max));
    }

    /** Durations are written in seconds and used in ticks. At least one tick unless 0 is written. */
    public int ticks(String key, double defSeconds, double maxSeconds) {
        double seconds = number(key, defSeconds, 0, maxSeconds);
        return seconds <= 0 ? 0 : Math.max(1, (int) Math.round(seconds * 20));
    }

    public boolean flag(String key, boolean def) {
        Object v = take(key);
        if (v == null || v instanceof Boolean) {
            return v == null ? def : (Boolean) v;
        }
        problem("'" + key + "' must be true or false, found '" + v + "', using " + def);
        return def;
    }

    /** A plain string. Null only when def is null and nothing is written. */
    public String string(String key, String def) {
        Object v = take(key);
        if (v instanceof ConfigurationSection || v instanceof List) {
            problem("'" + key + "' must be one text, using '" + def + "'");
            return def;
        }
        return v == null ? def : String.valueOf(v);
    }

    /** One of the listed lower-case words. */
    public String choice(String key, String def, String... options) {
        String v = string(key, def);
        String low = v == null ? null : v.toLowerCase(Locale.ROOT).trim();
        if (low == null || Arrays.asList(options).contains(low)) {
            return low;
        }
        problem("'" + key + "' must be one of " + String.join(", ", options) + ", found '" + v + "', using " + def);
        return def;
    }

    /** A text for players: one string, or {ru_ru: ..., en_en: ...}. */
    public String text(String key, String def) {
        Object v = take(key);
        if (v instanceof ConfigurationSection) {
            return pick((ConfigurationSection) v, def);
        }
        return v == null ? def : String.valueOf(v);
    }

    /** A text of config.yml in the language of the server: one string, or {ru_ru: ..., en_en: ...}. */
    public static String local(ConfigurationSection config, String path, String def) {
        Object v = config.get(path);
        if (v instanceof ConfigurationSection) {
            ConfigurationSection s = (ConfigurationSection) v;
            Object own = s.get(String.valueOf(config.get("language")).toLowerCase(Locale.ROOT));
            v = own != null ? own : s.get("en_en");
        }
        return v == null ? def : String.valueOf(v);
    }

    /** Several lines: a string, a list, or either of them per language. */
    public List<String> lines(String key) {
        Object v = take(key);
        if (v instanceof ConfigurationSection) {
            ConfigurationSection s = (ConfigurationSection) v;
            Object own = s.get(problems.language);
            v = own != null ? own : s.get("en_en") != null ? s.get("en_en") : s.getValues(false).values().stream().findFirst().orElse(null);
        }
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            ((List<?>) v).forEach(x -> out.add(String.valueOf(x)));
            return out;
        }
        return v == null ? Collections.emptyList() : Collections.singletonList(String.valueOf(v));
    }

    private String pick(ConfigurationSection s, String def) {
        for (String language : new String[] {problems.language, "en_en", "ru_ru"}) {
            String t = s.getString(language);
            if (t != null) {
                return t;
            }
        }
        problem("'" + s.getName() + "' has no text for " + problems.language);
        return def;
    }

    public Material material(String key, String def) {
        String v = string(key, def);
        Material m = Compat.material(v);
        if (m == null && v != null && !v.equals(def)) {
            problem("'" + key + "': this server has no material '" + v + "', using " + def);
            return Compat.material(def);
        }
        return m;
    }

    /** "A|B" takes the first type the server knows. Null when there is none; that is reported. */
    public EntityType entity(String key, String def) {
        String v = string(key, def);
        EntityType t = Compat.entity(v);
        if (t == null || !t.isSpawnable()) {
            problem("'" + key + "': this server has no entity '" + v + "'" + (v != null && v.contains("|") ? "" : " (a fallback can be written: NEW_MOB|ZOMBIE)"));
            return null;
        }
        return t;
    }

    /** "#RRGGBB" as three numbers. */
    public int[] color(String key, String def) {
        String v = string(key, def).trim();
        String hex = v.startsWith("#") ? v.substring(1) : v;
        if (!hex.matches("[0-9a-fA-F]{6}")) {
            problem("'" + key + "' must look like #FF8800, found '" + v + "'");
            hex = def.replace("#", "");
        }
        int n = Integer.parseInt(hex, 16);
        return new int[] {n >> 16 & 255, n >> 8 & 255, n & 255};
    }

    /** A nested block; empty when it is missing. The caller finishes it. */
    public Params child(String key) {
        Object v = take(key);
        if (v != null && !(v instanceof ConfigurationSection)) {
            problem("'" + key + "' must be a block of settings");
        }
        return new Params(v instanceof ConfigurationSection ? (ConfigurationSection) v : null, where + ", " + key, problems);
    }

    /** A list of blocks: "- {type: slam, damage: 5}". */
    public List<Params> children(String key, String title) {
        Object v = take(key);
        List<Params> out = new ArrayList<>();
        if (v == null) {
            return out;
        }
        if (!(v instanceof List)) {
            problem("'" + key + "' must be a list, every line starts with a dash");
            return out;
        }
        int i = 0;
        for (Object o : (List<?>) v) {
            i++;
            if (o instanceof Map) {
                out.add(new Params(section((Map<?, ?>) o), where + ", " + title + " " + i, problems));
            } else {
                problem(title + " " + i + " must look like {key: value}, found '" + o + "'");
            }
        }
        return out;
    }

    /** The same settings under a more exact name, so that problems point to the right place. */
    public Params named(String suffix) {
        Params p = new Params(from, where + suffix, problems);
        p.known.addAll(known);
        return p;
    }

    /** All keys with plain values, in order. */
    public Map<String, Object> values() {
        known.addAll(from.getKeys(false));
        return new LinkedHashMap<>(from.getValues(false));
    }

    /** Call last: reports settings nobody has read. */
    public void finish() {
        for (String key : from.getKeys(false)) {
            if (!known.contains(key)) {
                String near = null;
                for (String k : known) {
                    if (near == null || distance(key, k) < distance(key, near)) {
                        near = k;
                    }
                }
                boolean close = near != null && distance(key, near) <= Math.max(1, key.length() / 3);
                problem("unknown setting '" + key + "'" + (close ? ", did you mean '" + near + "'?" : ", known: " + String.join(", ", known)));
            }
        }
    }

    static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            row[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int next = Math.min(Math.min(row[j], row[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = row[j];
                row[j] = next;
            }
        }
        return row[b.length()];
    }
}
