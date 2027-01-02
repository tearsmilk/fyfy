package me.tearsmilk.totemsfy.totem;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Settings of one ability from totems.yml. */
public final class Params {

    private final Map<String, Object> values = new HashMap<>();

    public Params(Map<?, ?> raw) {
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            values.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), e.getValue());
        }
    }

    public String str(String key, String def) {
        Object v = values.get(key);
        return v == null ? def : String.valueOf(v);
    }

    public double num(String key, double def) {
        Object v = values.get(key);
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        try {
            return v == null ? def : Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public int integer(String key, int def) {
        return (int) Math.round(num(key, def));
    }

    /** Seconds in the config, ticks in the code. */
    public int ticks(String key, double defSeconds) {
        return (int) Math.round(num(key, defSeconds) * 20D);
    }

    /** Area abilities stay inside one Folia region and never scan half the world. */
    public double radius(double def) {
        return Math.max(1D, Math.min(24D, num("radius", def)));
    }
}
