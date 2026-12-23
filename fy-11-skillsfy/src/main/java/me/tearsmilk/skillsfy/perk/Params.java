package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Scale;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The settings of one effect from perks.yml. Remembers what was asked, so that a mistyped name can be told to the owner. */
public final class Params {

    private final Map<String, Object> map = new LinkedHashMap<>();
    private final Map<String, List<String>> groups;
    private final Set<String> asked = new TreeSet<>();
    /** Numbers for the description of the perk. */
    private final Map<String, Scale> scales = new LinkedHashMap<>();

    public Params(Map<?, ?> source, Map<String, List<String>> groups) {
        source.forEach((k, v) -> map.put(String.valueOf(k), v));
        this.groups = groups;
    }

    private Object get(String key) {
        asked.add(key);
        return map.get(key);
    }

    /** @throws IllegalArgumentException when the value is not a number or is missing and has no default */
    public Scale scale(String key, Double def) {
        Object v = get(key);
        if (v == null && def == null) {
            throw new IllegalArgumentException(key + " is missing");
        }
        try {
            Scale s = v == null ? Scale.of(def) : Scale.parse(v);
            scales.put(key, s);
            return s;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + ": " + e.getMessage());
        }
    }

    public String text(String key, String def) {
        Object v = get(key);
        if (v == null && def == null) {
            throw new IllegalArgumentException(key + " is missing");
        }
        return v == null ? def : String.valueOf(v);
    }

    /** One of these words. */
    public String word(String key, String def, String... allowed) {
        String v = text(key, def);
        for (String a : allowed) {
            if (a.equals(v)) {
                return v;
            }
        }
        throw new IllegalArgumentException(key + ": \"" + v + "\", possible: " + String.join(", ", allowed));
    }

    public boolean flag(String key) {
        Object v = get(key);
        if (v != null && !(v instanceof Boolean)) {
            throw new IllegalArgumentException(key + ": \"" + v + "\", possible: true, false");
        }
        return Boolean.TRUE.equals(v);
    }

    /** null when it is not set */
    public Match match(String key) {
        Object v = get(key);
        try {
            return v == null ? null : Match.parse(v, groups);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + ": " + e.getMessage());
        }
    }

    public Map<?, ?> map(String key) {
        Object v = get(key);
        if (v != null && !(v instanceof Map)) {
            throw new IllegalArgumentException(key + ": {...} is expected");
        }
        return v == null ? Collections.emptyMap() : (Map<?, ?>) v;
    }

    public Map<String, List<String>> groups() {
        return groups;
    }

    public boolean has(String key) {
        return map.containsKey(key);
    }

    /** What stands in the file and nobody wanted. */
    public Set<String> unknown() {
        Set<String> out = new TreeSet<>(map.keySet());
        out.removeAll(asked);
        return out;
    }

    public Set<String> known() {
        return asked;
    }

    public Map<String, Scale> scales() {
        return scales;
    }
}
