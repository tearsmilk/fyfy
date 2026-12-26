package me.tearsmilk.rainfy.api;

import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Arguments of an action or condition. Every one can be given by place or by name, so these are equal:
 * <pre>
 * potion strength 2 10s
 * potion strength time=10s level=2
 * {do: potion, type: strength, level: 2, time: 10s}
 * </pre>
 * Values with spaces go in quotes. Numbers can be ranges ("2-6") and placeholders ("{value}").
 */
public final class ActionArgs {

    private final String raw;
    private final List<String> positional = new ArrayList<>();
    private final Map<String, String> named = new LinkedHashMap<>();
    private final Conf conf;

    public ActionArgs(String raw, Conf conf) {
        this.raw = raw.trim();
        this.conf = conf;
        for (String token : split(this.raw)) {
            int eq = token.indexOf('=');
            if (eq > 0 && token.substring(0, eq).matches("[A-Za-z][A-Za-z_-]*")) {
                named.put(token.substring(0, eq).toLowerCase(Locale.ROOT), token.substring(eq + 1));
            } else {
                positional.add(token);
            }
        }
        for (String key : conf.map().keySet()) {
            String v = conf.str(key, null);
            if (v != null) {
                named.put(key.toLowerCase(Locale.ROOT), v);
            }
        }
    }

    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder now = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (char c : text.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
                any = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (any) {
                    out.add(now.toString());
                }
                now.setLength(0);
                any = false;
            } else {
                now.append(c);
                any = true;
            }
        }
        if (any) {
            out.add(now.toString());
        }
        return out;
    }

    private String find(int index, String name) {
        String v = named.get(name);
        return v != null ? v : index >= 0 && index < positional.size() ? positional.get(index) : null;
    }

    /** The value as written, without placeholders filled. For checks while loading. */
    public String written(int index, String name) {
        return find(index, name);
    }

    public boolean has(int index, String name) {
        return find(index, name) != null;
    }

    /** @param index place, or -1 when it can only be given by name */
    public String str(RainContext context, int index, String name, String def) {
        String v = find(index, name);
        return v == null ? def : context == null ? v : context.fill(v);
    }

    public double num(RainContext context, int index, String name, double def) {
        return Ranges.roll(str(context, index, name, null), def);
    }

    public int integer(RainContext context, int index, String name, int def) {
        return (int) Math.round(num(context, index, name, def));
    }

    /** Duration in ticks; a plain number is seconds. */
    public int ticks(RainContext context, int index, String name, int def) {
        String v = str(context, index, name, null);
        if (v == null) {
            return def;
        }
        return Ranges.valid(v) ? (int) Math.round(Ranges.roll(v, 0) * 20) : Times.ticks(v, def);
    }

    public boolean flag(RainContext context, String name, boolean def) {
        String v = str(context, -1, name, null);
        return v == null ? def : v.equalsIgnoreCase("true") || v.equalsIgnoreCase("yes");
    }

    /** The whole line after the name (or "text" in the long form), placeholders filled, colours not applied. */
    public String text(RainContext context) {
        String t = conf.has("text") ? conf.str("text", "") : raw;
        return context == null ? t : context.fill(t);
    }

    public int size() {
        return positional.size();
    }

    /** The long form of the action: lists and nested maps. Empty for the short form. */
    public Conf conf() {
        return conf;
    }

    /** Compares numbers as numbers and everything else as text. Operators: == != < <= > >= */
    public static boolean compare(String left, String operator, String right) {
        int order;
        try {
            order = Double.compare(Double.parseDouble(left.trim().replace(",", "")), Double.parseDouble(right.trim()));
        } catch (NumberFormatException e) {
            boolean same = left.trim().equalsIgnoreCase(right.trim());
            return operator.equals("!=") ? !same : same && (operator.equals("==") || operator.equals("="));
        }
        switch (operator) {
            case "=":
            case "==": return order == 0;
            case "!=": return order != 0;
            case "<": return order < 0;
            case "<=": return order <= 0;
            case ">": return order > 0;
            case ">=": return order >= 0;
            default: return false;
        }
    }

    public static boolean isOperator(String text) {
        return text != null && text.matches("==?|!=|<=?|>=?");
    }
}
