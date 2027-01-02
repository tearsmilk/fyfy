package me.tearsmilk.startyfy.axe;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One state of a block: "minecraft:oak_stairs[facing=north,half=top]". There is one object per state,
 * so two states are compared with ==. Knows nothing about the server; {@link Blocks} connects it with real blocks.
 */
public final class State {

    private static final Map<String, State> ALL = new ConcurrentHashMap<>();
    public static final State AIR = of("minecraft:air");

    public final String text;
    /** "minecraft:oak_stairs" */
    public final String type;
    private final TreeMap<String, String> properties;
    private final boolean air;
    /** What the server side knows about the state, filled in by {@link Blocks}. */
    volatile Object server;

    private State(String type, TreeMap<String, String> properties) {
        this.type = type;
        this.properties = properties;
        this.text = text(type, properties);
        this.air = type.equals("minecraft:air") || type.equals("minecraft:cave_air") || type.equals("minecraft:void_air");
    }

    private static String text(String type, TreeMap<String, String> properties) {
        if (properties.isEmpty()) {
            return type;
        }
        StringBuilder s = new StringBuilder(type).append('[');
        for (Map.Entry<String, String> e : properties.entrySet()) {
            s.append(e.getKey()).append('=').append(e.getValue()).append(',');
        }
        s.setCharAt(s.length() - 1, ']');
        return s.toString();
    }

    /** @throws IllegalArgumentException when the text is not written like a block state */
    public static State of(String text) {
        State s = ALL.get(text);
        if (s != null) {
            return s;
        }
        int open = text.indexOf('[');
        TreeMap<String, String> properties = new TreeMap<>();
        String type = open < 0 ? text : text.substring(0, open);
        if (open >= 0) {
            if (!text.endsWith("]")) {
                throw new IllegalArgumentException(text);
            }
            String inside = text.substring(open + 1, text.length() - 1);
            for (String pair : inside.isEmpty() ? new String[0] : inside.split(",")) {
                int eq = pair.indexOf('=');
                if (eq < 1) {
                    throw new IllegalArgumentException(text);
                }
                properties.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        if (type.isEmpty()) {
            throw new IllegalArgumentException(text);
        }
        return of(type.indexOf(':') < 0 ? "minecraft:" + type : type, properties);
    }

    private static State of(String type, TreeMap<String, String> properties) {
        State made = new State(type, properties);
        State old = ALL.putIfAbsent(made.text, made);
        return old == null ? made : old;
    }

    public boolean isAir() {
        return air;
    }

    /** "oak_stairs" */
    public String shortType() {
        return type.startsWith("minecraft:") ? type.substring(10) : type;
    }

    /** The value of a property, or null. */
    public String get(String property) {
        return properties.get(property);
    }

    public Map<String, String> properties() {
        return java.util.Collections.unmodifiableMap(properties);
    }

    /** The same block with one property changed; without this property the state stays as it is. */
    public State with(String property, String value) {
        if (!properties.containsKey(property) || properties.get(property).equals(value)) {
            return this;
        }
        TreeMap<String, String> changed = new TreeMap<>(properties);
        changed.put(property, value);
        return of(type, changed);
    }

    /** The same block with the given properties instead of its own ones. */
    public State with(Map<String, String> all) {
        return of(type, new TreeMap<>(all));
    }

    @Override
    public String toString() {
        return text;
    }
}
