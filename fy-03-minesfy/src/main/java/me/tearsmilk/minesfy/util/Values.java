package me.tearsmilk.minesfy.util;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads settings and remembers those that are something else than expected, instead of silently using the default. */
public final class Values {

    private final ConfigurationSection yaml;
    private final List<String> problems = new ArrayList<>();

    public Values(ConfigurationSection yaml) {
        this.yaml = yaml;
    }

    /** One line for each bad value, for the console. */
    public List<String> problems() {
        return problems;
    }

    public void bad(String key, Object value, String why) {
        problems.add(key + ": \"" + value + "\" " + why);
    }

    public double number(String key, double def) {
        return number(yaml, key, key, def);
    }

    private double number(ConfigurationSection in, String key, String path, double def) {
        Object value = in.get(key);
        if (value instanceof Number && !Double.isNaN(((Number) value).doubleValue()) && !Double.isInfinite(((Number) value).doubleValue())) {
            return ((Number) value).doubleValue();
        }
        if (value != null) {
            bad(path, value, "is not a number (write 5.5, not 5,5 and without quotes), " + (def == Math.rint(def) ? String.valueOf((long) def) : def) + " is used");
        }
        return def;
    }

    public int whole(String key, int def) {
        return (int) number(key, def);
    }

    public boolean flag(String key, boolean def) {
        Object value = yaml.get(key);
        if (value != null && !(value instanceof Boolean)) {
            bad(key, value, "is neither true nor false, " + def + " is used");
        }
        return value instanceof Boolean ? (Boolean) value : def;
    }

    public <E extends Enum<E>> E constant(Class<E> type, String key, E def) {
        String text = yaml.getString(key);
        if (text == null) {
            return def;
        }
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            bad(key, text, "is not one of " + Arrays.toString(type.getEnumConstants()).toLowerCase(Locale.ROOT) + ", " + def.name().toLowerCase(Locale.ROOT) + " is used");
            return def;
        }
    }

    /** "4-7" or "5"; two numbers. */
    public int[] range(String key, int low, int high) {
        String text = yaml.getString(key);
        if (text == null) {
            return new int[] {low, high};
        }
        String[] p = text.split("-", 2);
        try {
            int first = Integer.parseInt(p[0].trim());
            return new int[] {first, p.length > 1 ? Integer.parseInt(p[1].trim()) : first};
        } catch (NumberFormatException e) {
            bad(key, text, "is not written like 4-7, " + low + "-" + high + " is used");
            return new int[] {low, high};
        }
    }

    /** "x y z yaw pitch", the last two may be missing. Null when there is none. */
    public double[] place(String key) {
        String text = yaml.getString(key);
        if (text == null) {
            return null;
        }
        String[] p = text.trim().split("\\s+");
        double[] out = new double[5];
        try {
            for (int i = 0; i < Math.max(3, Math.min(5, p.length)); i++) {
                out[i] = Double.parseDouble(p[i]);
            }
            return out;
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            bad(key, text, "is not a place, write it like 10.5 64 -3.5 90 0. It is not used");
            return null;
        }
    }

    /** Names with their shares, in the order of the file. */
    public Map<String, Double> shares(String key) {
        Map<String, Double> out = new LinkedHashMap<>();
        ConfigurationSection in = yaml.getConfigurationSection(key);
        if (in != null) {
            for (String name : in.getKeys(false)) {
                out.put(name, number(in, name, key + ", " + name, 0));
            }
        } else if (yaml.get(key) != null) {
            bad(key, yaml.get(key), "is not a list of lines like \"name: 10\", it is empty now");
        }
        return out;
    }
}
