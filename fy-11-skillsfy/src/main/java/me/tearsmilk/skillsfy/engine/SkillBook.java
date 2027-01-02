package me.tearsmilk.skillsfy.engine;

import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads skills.yml. */
public final class SkillBook {

    private SkillBook() {}

    /** @return skills in the order of the file; one with a mistake is reported and the good part of it is used */
    public static Map<String, Skill> read(YamlConfiguration yaml, Problems problems) {
        Map<String, List<String>> groups = groups(yaml);
        Map<String, Skill> skills = new LinkedHashMap<>();
        ConfigurationSection all = yaml.getConfigurationSection("skills");
        if (all == null) {
            problems.add("skills.yml", "skills:");
            return skills;
        }
        for (String key : all.getKeys(false)) {
            ConfigurationSection y = all.getConfigurationSection(key);
            String id = key.toLowerCase(Locale.ROOT);
            String where = "skills.yml: " + key;
            if (y == null || !id.matches("[a-z0-9_-]+")) {
                problems.add(where, String.valueOf(all.get(key)));
                continue;
            }
            if (!y.getBoolean("enabled", true)) {
                continue;
            }
            Map<Source.Type, List<Source>> sources = new EnumMap<>(Source.Type.class);
            int n = 0;
            for (Map<?, ?> s : y.getMapList("sources")) {
                n++;
                Source source = source(s, groups, where + ", sources " + n, problems);
                if (source != null) {
                    sources.computeIfAbsent(source.type, t -> new ArrayList<>()).add(source);
                }
            }
            String color = color(y, "color", "#FFFFFF", where, problems);
            skills.put(id, new Skill(id, y.getString("name", key), Collections.unmodifiableList(y.getStringList("description")), y.getString("icon", "BOOK"),
                    color, color(y, "color-to", color, where, problems), y.getInt("points-every", 1), y.getInt("points", 1), sources, steps(y, where, problems)));
        }
        return skills;
    }

    /** groups: of a file, names in capitals. */
    public static Map<String, List<String>> groups(YamlConfiguration yaml) {
        Map<String, List<String>> groups = new HashMap<>();
        ConfigurationSection g = yaml.getConfigurationSection("groups");
        if (g != null) {
            g.getKeys(false).forEach(k -> groups.put(k.toUpperCase(Locale.ROOT), g.getStringList(k)));
        }
        return groups;
    }

    private static String color(ConfigurationSection y, String key, String def, String where, Problems problems) {
        String c = y.getString(key, def);
        if (!c.matches("#[0-9a-fA-F]{6}")) {
            problems.add(where + ", " + key, c);
            return "#FFFFFF";
        }
        return c;
    }

    /** XP for each level: "levels: [100, 200]" or base + add * n ^ power, n from 0. */
    private static double[] steps(ConfigurationSection y, String where, Problems problems) {
        int max = y.getInt("max-level", 100);
        if (max < 1 || max > 10_000) {
            problems.add(where + ", max-level", String.valueOf(max));
            max = Math.max(1, Math.min(10_000, max));
        }
        double[] steps = new double[max];
        List<Double> list = y.getDoubleList("levels");
        double base = y.getDouble("levels.base", 100);
        double add = y.getDouble("levels.add", 50);
        double power = y.getDouble("levels.power", 1);
        for (int i = 0; i < max; i++) {
            double need = list.isEmpty() ? base + add * Math.pow(i, power) : list.get(Math.min(i, list.size() - 1));
            if (!(need > 0) || need > 1e12) {
                problems.add(where + ", levels", (i + 1) + ": " + need);
                need = 100;
                while (i < max) {
                    steps[i++] = need;
                }
                break;
            }
            steps[i] = Math.ceil(need);
        }
        return steps;
    }

    private static Source source(Map<?, ?> s, Map<String, List<String>> groups, String where, Problems problems) {
        Source.Type type;
        try {
            type = Source.Type.valueOf(String.valueOf(s.get("type")).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add(where + ", type", String.valueOf(s.get("type")));
            return null;
        }
        Map<String, Double> lines = new HashMap<>();
        Object xp = s.get("xp");
        if (xp instanceof Number) {
            lines.put("*", ((Number) xp).doubleValue());
        } else if (xp instanceof Map) {
            ((Map<?, ?>) xp).forEach((k, v) -> {
                if (v instanceof Number) {
                    lines.put(String.valueOf(k), ((Number) v).doubleValue());
                } else {
                    problems.add(where + ", xp " + k, String.valueOf(v));
                }
            });
        }
        if (lines.isEmpty()) {
            problems.add(where + ", xp", String.valueOf(xp));
            return null;
        }
        if (type == Source.Type.HURT && lines.size() == 1 && lines.containsKey("FALL")) {
            type = Source.Type.FALL;
        }
        if (type == Source.Type.BREAK && Boolean.TRUE.equals(s.get("ripe"))) {
            Map<String, Double> ripe = new HashMap<>();
            lines.forEach((k, v) -> {
                String word = k.trim().toUpperCase(Locale.ROOT);
                List<String> group = word.startsWith("#") ? groups.get(word.substring(1)) : null;
                if (group == null) {
                    ripe.put(word.startsWith("#") ? word : word + " RIPE", v);
                } else {
                    group.forEach(g -> ripe.putIfAbsent(g.toUpperCase(Locale.ROOT) + " RIPE", lines.getOrDefault(g, v)));
                }
            });
            lines.clear();
            lines.putAll(ripe);
        }
        List<String> unknown = new ArrayList<>();
        Keys tool = null;
        Object t = s.get("tool");
        Object w = s.get("with");
        Object weapon = s.get("weapon"); // "projectile", "melee" or what is in the hand
        if (weapon != null) {
            String word = String.valueOf(weapon).toLowerCase(Locale.ROOT);
            if (word.equals("projectile") || word.equals("melee")) {
                w = word;
            } else {
                w = "melee";
                t = weapon;
            }
        }
        if (t != null) {
            List<String> words = new ArrayList<>();
            if (t instanceof List) {
                ((List<?>) t).forEach(q -> words.add(String.valueOf(q)));
            } else {
                words.add(String.valueOf(t));
            }
            tool = Keys.of(words, groups, unknown);
        }
        Source.With with = Source.With.ANY;
        if (w != null) {
            try {
                with = Source.With.valueOf(String.valueOf(w).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                problems.add(where + ", with", String.valueOf(w));
            }
        }
        Source source = new Source(type, new Keys(lines, groups, unknown), tool, with);
        unknown.forEach(u -> problems.add(where, u));
        return source;
    }
}
