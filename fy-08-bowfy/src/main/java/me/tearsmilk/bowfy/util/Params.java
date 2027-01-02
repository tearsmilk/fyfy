package me.tearsmilk.bowfy.util;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Settings of one building block, read from a YAML map. */
public final class Params {

    private final Map<String, Object> values = new HashMap<>();

    public Params(Map<?, ?> raw) {
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            values.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), e.getValue());
        }
    }

    public Params(ConfigurationSection section) {
        this(section == null ? Collections.emptyMap() : section.getValues(false));
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    public String str(String key, String def) {
        Object v = values.get(key);
        return v == null ? def : String.valueOf(v);
    }

    public double num(String key, double def) {
        Object v = values.get(key);
        double n = def;
        if (v instanceof Number) {
            n = ((Number) v).doubleValue();
        } else if (v != null) {
            try {
                n = Double.parseDouble(String.valueOf(v));
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return Double.isNaN(n) || Double.isInfinite(n) ? def : n;
    }

    public double num(String key, double def, double min, double max) {
        return Math.max(min, Math.min(max, num(key, def)));
    }

    public int integer(String key, int def) {
        return (int) Math.round(num(key, def));
    }

    public int integer(String key, int def, int min, int max) {
        return Math.max(min, Math.min(max, integer(key, def)));
    }

    public boolean flag(String key, boolean def) {
        Object v = values.get(key);
        return v == null ? def : Boolean.parseBoolean(String.valueOf(v));
    }

    /** Seconds in the config, ticks in the code. */
    public int ticks(String key, double defSeconds) {
        return (int) Math.round(num(key, defSeconds, 0D, 3600D) * 20D);
    }

    /** Areas stay inside one Folia region and never scan half the world. */
    public double radius(double def) {
        return num("radius", def, 0.5D, 16D);
    }

    public Params child(String key) {
        Object v = values.get(key);
        if (v instanceof ConfigurationSection) {
            return new Params((ConfigurationSection) v);
        }
        return new Params(v instanceof Map ? (Map<?, ?>) v : Collections.emptyMap());
    }

    /** A list of texts; a single text counts as a list of one. */
    public List<String> strings(String key) {
        Object v = values.get(key);
        if (v == null) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                out.add(String.valueOf(o));
            }
        } else if (!String.valueOf(v).isEmpty()) {
            out.add(String.valueOf(v));
        }
        return out;
    }

    /** A list of nested maps, for example a list of actions. */
    public List<Params> list(String key) {
        Object v = values.get(key);
        if (!(v instanceof List)) {
            return Collections.emptyList();
        }
        List<Params> out = new ArrayList<>();
        for (Object o : (List<?>) v) {
            if (o instanceof Map) {
                out.add(new Params((Map<?, ?>) o));
            }
        }
        return out;
    }
}
