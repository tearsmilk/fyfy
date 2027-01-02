package me.tearsmilk.enchantfy.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Brings a file of an older version to the present one. The jar still has the old original, so what the owner has
 * changed is known: the new file is taken, and his changes go into it.
 */
public final class Upgrade {

    private Upgrade() {}

    public interface Original {
        String of(int version) throws IOException;
    }

    /** Every setting by its path, lists as a whole. Keys are joined with a line break, no key has one. */
    private static Map<String, Object> values(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\n');
        y.loadFromString(text);
        Map<String, Object> out = new LinkedHashMap<>();
        y.getValues(true).forEach((k, v) -> {
            if (!(v instanceof ConfigurationSection)) {
                out.put(k, v);
            }
        });
        return out;
    }

    /**
     * @param own       what the owner has
     * @param before    the original of the version he had
     * @param now       the file of this version
     * @param deletions a setting he has taken out is left out again
     * @param lost      gets the names of changes that found no place
     * @return his changes in the new file
     */
    public static String merge(String own, String before, String now, boolean deletions, List<String> lost) throws InvalidConfigurationException {
        Map<String, Object> mine = values(own);
        Map<String, Object> old = values(before);
        Map<String, Object> next = values(now);
        String out = now;
        for (Map.Entry<String, Object> e : mine.entrySet()) {
            boolean gone = old.containsKey(e.getKey()) && !next.containsKey(e.getKey()); // the new version has no use for it
            if (gone && !e.getValue().equals(old.get(e.getKey()))) {
                lost.add(e.getKey().replace('\n', '.'));
            }
            if (!e.getKey().endsWith("-version") && !gone && !e.getValue().equals(old.get(e.getKey()))) {
                out = set(out, e.getKey(), e.getValue(), lost);
            }
        }
        if (deletions) {
            for (String key : old.keySet()) {
                if (!mine.containsKey(key) && values(out).containsKey(key)) {
                    out = set(out, gone(key, mine, old, next), null, lost);
                }
            }
            for (String section : empty(own)) { // "multipliers: {}" and not a name without anything behind it
                if (!empty(before).contains(section) && !values(out).containsKey(section)) {
                    out = set(out, section, new LinkedHashMap<String, Object>(), lost);
                }
            }
        }
        return out;
    }

    /** The whole section around a setting that was taken out, when nothing of it is left and the new file added nothing to it. */
    private static String gone(String key, Map<String, Object> mine, Map<String, Object> old, Map<String, Object> next) {
        String out = key;
        for (int cut = key.lastIndexOf('\n'); cut > 0; cut = key.lastIndexOf('\n', cut - 1)) {
            String inside = key.substring(0, cut + 1);
            if (mine.containsKey(key.substring(0, cut)) || mine.keySet().stream().anyMatch(k -> k.startsWith(inside))
                    || next.keySet().stream().anyMatch(k -> k.startsWith(inside) && !old.containsKey(k))) {
                break;
            }
            out = key.substring(0, cut);
        }
        return out;
    }

    /** Sections with nothing in them. */
    private static List<String> empty(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\n');
        y.loadFromString(text);
        List<String> out = new ArrayList<>();
        y.getValues(true).forEach((k, v) -> {
            if (v instanceof ConfigurationSection && ((ConfigurationSection) v).getKeys(false).isEmpty()) {
                out.add(k);
            }
        });
        return out;
    }

    private static String set(String text, String path, Object value, List<String> lost) throws InvalidConfigurationException {
        String[] keys = path.split("\n");
        String done = YamlText.set(text, value == null ? null : flow(value), keys);
        for (int depth = keys.length - 1; done == null && depth > 0; depth--) { // it stands inside of braces: that whole line is written again
            YamlConfiguration y = new YamlConfiguration();
            y.options().pathSeparator('\n');
            y.loadFromString(text);
            y.set(path, value);
            String[] outer = Arrays.copyOf(keys, depth);
            Object all = y.get(String.join("\n", outer));
            done = all == null ? null : YamlText.set(text, flow(all), outer);
        }
        if (done == null) {
            lost.add(path.replace('\n', '.'));
        }
        return done == null ? text : done;
    }

    /**
     * @param key    where the file says its version; without it the file is of version 1
     * @param before gives the original of a version
     * @param renamed gives keys of older versions their name of today
     * @return the copy of the old file, or null when there was nothing to do
     */
    public static File file(File file, String key, Original before, String now, boolean deletions, List<String> lost, UnaryOperator<String> renamed) throws IOException, InvalidConfigurationException {
        byte[] content = SafeFile.read(file);
        if (content == null) {
            return null;
        }
        String own = SafeFile.text(content);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(now);
        int version = Math.max(1, SafeFile.parse(content).getInt(key, 1));
        if (version >= y.getInt(key, 1)) {
            return null;
        }
        String next = merge(renamed.apply(own), renamed.apply(before.of(version)), now, deletions, lost);
        SafeFile.parse(next.getBytes(StandardCharsets.UTF_8));
        File copy = SafeFile.copy(file, content, "before-update");
        SafeFile.write(file, next);
        return copy;
    }

    /** As it stands behind a key. */
    static String flow(Object value) {
        if (value instanceof ConfigurationSection) {
            return flow(((ConfigurationSection) value).getValues(false));
        }
        if (value instanceof Map) {
            List<String> out = new ArrayList<>();
            ((Map<?, ?>) value).forEach((k, v) -> out.add(k + ": " + flow(v)));
            return "{" + String.join(", ", out) + "}";
        }
        if (value instanceof List) {
            List<String> out = new ArrayList<>();
            ((List<?>) value).forEach(v -> out.add(flow(v)));
            return "[" + String.join(", ", out) + "]";
        }
        if (value instanceof Double && (Double) value == Math.rint((Double) value) && Math.abs((Double) value) < 1e15) {
            return String.valueOf(((Double) value).longValue());
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        String text = String.valueOf(value);
        return text.matches("[A-Za-z][A-Za-z0-9_]*") && !text.matches("(?i)y|n|yes|no|on|off|true|false|null") || text.matches("\\d+(\\.\\d+)?(-\\d+(\\.\\d+)?)?") ? text
                : "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
