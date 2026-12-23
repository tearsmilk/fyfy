package me.tearsmilk.rainfy.util;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * A read-only view of a YAML node made of plain maps and lists. Unlike ConfigurationSection it also works
 * for maps inside lists. Reading never fails: a wrong type gives the default.
 */
public final class Conf {

    public static final Conf EMPTY = new Conf(Collections.<String, Object>emptyMap());

    private final Map<String, Object> map;

    public Conf(Map<String, Object> map) {
        this.map = map;
    }

    /** @param texts applied to every string value, for example to resolve {lang:...} */
    public static Conf of(ConfigurationSection section, UnaryOperator<String> texts) {
        return section == null ? EMPTY : new Conf(asMap(plain(section, texts)));
    }

    /** Sections and maps become LinkedHashMap, lists become ArrayList. */
    private static Object plain(Object node, UnaryOperator<String> texts) {
        if (node instanceof ConfigurationSection) {
            return plain(((ConfigurationSection) node).getValues(false), texts);
        }
        if (node instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                out.put(String.valueOf(e.getKey()), plain(e.getValue(), texts));
            }
            return out;
        }
        if (node instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object o : (List<?>) node) {
                out.add(plain(o, texts));
            }
            return out;
        }
        return node instanceof String ? texts.apply((String) node) : node;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object node) {
        return (Map<String, Object>) node;
    }

    /** A map from a list element or value; EMPTY for anything else. */
    public static Conf from(Object node) {
        return node instanceof Map ? new Conf(asMap(node)) : EMPTY;
    }

    public Map<String, Object> map() {
        return map;
    }

    public boolean has(String key) {
        return map.get(key) != null;
    }

    public Object raw(String key) {
        return map.get(key);
    }

    public String str(String key, String def) {
        Object o = map.get(key);
        return o == null || o instanceof Map || o instanceof List ? def : String.valueOf(o);
    }

    public double num(String key, double def) {
        return Ranges.roll(str(key, null), def);
    }

    public int integer(String key, int def) {
        return (int) Math.round(num(key, def));
    }

    public boolean bool(String key, boolean def) {
        String s = str(key, null);
        return s == null ? def : s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes") || s.equalsIgnoreCase("on");
    }

    /** Duration in ticks, see {@link Times}. */
    public int ticks(String key, int def) {
        return Times.ticks(str(key, null), def);
    }

    public Conf sub(String key) {
        return from(map.get(key));
    }

    /** A list; a single value counts as a list of one. */
    public List<Object> list(String key) {
        Object o = map.get(key);
        if (o == null) {
            return Collections.emptyList();
        }
        return o instanceof List ? new ArrayList<Object>((List<?>) o) : Collections.singletonList(o);
    }

    public List<String> strings(String key) {
        List<String> out = new ArrayList<>();
        for (Object o : list(key)) {
            out.add(String.valueOf(o));
        }
        return out;
    }
}
