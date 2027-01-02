package me.tearsmilk.skillsfy.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Words with values: "STONE", "*_ORE", "#ores" (a list from groups:), "*". The most exact line wins: the word itself, then a group,
 * then the longest pattern, "*" last. A "!" before a word of a list takes it out. Small and capital letters are the same. Any thread.
 */
public final class Keys {

    private static final Double NONE = Double.NaN;

    private final Map<String, Double> exact = new java.util.HashMap<>();
    private final Map<String, Double> grouped = new java.util.HashMap<>();
    /** Longest first. */
    private final List<String> patterns = new ArrayList<>();
    private final List<Double> values = new ArrayList<>();
    /** What does not belong to the pattern of a group. */
    private final Map<String, List<Keys>> without = new java.util.HashMap<>();
    /** Lines with "!" beside the others. */
    private final List<Keys> out = new ArrayList<>();
    /** Value of "*". */
    private Double any = NONE;
    private final ConcurrentHashMap<String, Double> asked = new ConcurrentHashMap<>();

    /** @param groups from groups: of skills.yml, names in capitals. @param unknown gets the lines whose group does not exist */
    public Keys(Map<String, Double> lines, Map<String, ? extends Collection<String>> groups, Collection<String> unknown) {
        Map<String, Double> wild = new java.util.HashMap<>();
        lines.forEach((line, value) -> {
            String key = line.trim().toUpperCase(Locale.ROOT);
            if (key.startsWith("#")) {
                Collection<String> group = groups.get(key.substring(1));
                if (group == null) {
                    unknown.add(line);
                    return;
                }
                List<Keys> not = new ArrayList<>();
                for (String g : group) {
                    if (g.trim().startsWith("!")) {
                        not.add(of(Collections.singleton(g.trim().substring(1))));
                    }
                }
                for (String g : group) {
                    String word = g.trim().toUpperCase(Locale.ROOT);
                    if (word.startsWith("!")) {
                        continue;
                    }
                    if (word.contains("*")) {
                        if (wild.putIfAbsent(word, value) == null && !not.isEmpty()) {
                            without.put(word, not);
                        }
                    } else {
                        grouped.put(word, value);
                    }
                }
            } else if (key.equals("*")) {
                any = value;
            } else if (key.startsWith("!")) {
                out.add(of(Collections.singleton(key.substring(1))));
            } else if (key.contains("*")) {
                wild.put(key, value);
            } else {
                exact.put(key, value);
            }
        });
        wild.keySet().stream().sorted((a, b) -> a.length() != b.length() ? b.length() - a.length() : a.compareTo(b)).forEach(k -> {
            patterns.add(k);
            values.add(wild.get(k));
        });
    }

    /** A list without values: every word counts 1. */
    public static Keys of(Collection<String> words) {
        return of(words, Collections.emptyMap(), new HashSet<>());
    }

    public static Keys of(Collection<String> words, Map<String, ? extends Collection<String>> groups, Collection<String> unknown) {
        Map<String, Double> lines = new java.util.HashMap<>();
        words.forEach(w -> lines.put(w, 1.0));
        return new Keys(lines, groups, unknown);
    }

    /** @param names what the thing is called, the most exact first. @return the value or 0 */
    public double get(String... names) {
        for (String name : names) {
            Double found = asked.get(name);
            if (found == null) {
                found = look(name.toUpperCase(Locale.ROOT));
                if (asked.size() < 5000) {
                    asked.put(name, found);
                }
            }
            if (!found.isNaN()) {
                return found;
            }
        }
        return any.isNaN() || names.length == 0 || refused(names[0].toUpperCase(Locale.ROOT)) ? 0 : any;
    }

    private boolean refused(String name) {
        for (Keys k : out) {
            if (k.has(name)) {
                return true;
            }
        }
        return false;
    }

    public boolean has(String... names) {
        return get(names) != 0;
    }

    private Double look(String name) {
        if (refused(name)) {
            return NONE;
        }
        Double v = exact.get(name);
        if (v == null) {
            v = grouped.get(name);
        }
        for (int i = 0; v == null && i < patterns.size(); i++) {
            if (matches(patterns.get(i), name)) {
                boolean taken = false;
                for (Keys not : without.getOrDefault(patterns.get(i), Collections.emptyList())) {
                    taken |= not.has(name);
                }
                v = taken ? null : values.get(i);
            }
        }
        return v == null ? NONE : v;
    }

    /** Stars anywhere stand for any letters. */
    static boolean matches(String pattern, String name) {
        String[] parts = pattern.split("\\*", -1);
        if (!name.startsWith(parts[0])) {
            return false;
        }
        int at = parts[0].length();
        for (int i = 1; i < parts.length - 1; i++) {
            int found = name.indexOf(parts[i], at);
            if (found < 0) {
                return false;
            }
            at = found + parts[i].length();
        }
        String end = parts[parts.length - 1];
        return parts.length == 1 ? name.equals(pattern) : name.length() - at >= end.length() && name.endsWith(end);
    }

    /** The words without stars, for checks and menus. */
    public Set<String> words() {
        Set<String> all = new HashSet<>(exact.keySet());
        all.addAll(grouped.keySet());
        return all;
    }
}
