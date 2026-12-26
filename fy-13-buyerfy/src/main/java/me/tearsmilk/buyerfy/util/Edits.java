package me.tearsmilk.buyerfy.util;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings changed from the game. Only the one line changes: the file is read fresh, so what the owner has written in
 * the meantime stays, and so do his comments.
 */
public final class Edits {

    private final BuyerFyPlugin plugin;

    public Edits(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param value null = delete. @return whether it is done and in use; the console says why not */
    public synchronized boolean set(String file, Object value, String... path) {
        File f = new File(plugin.getDataFolder(), file);
        try {
            byte[] now = Files.readAllBytes(f.toPath());
            YamlConfiguration yaml = SafeFile.parse(now);
            String text = YamlText.set(SafeFile.text(now), value == null ? null : flow(value), path);
            if (text == null) { // written in a way that has to be turned around
                yaml.set(String.join(".", path), value);
                text = yaml.saveToString();
                plugin.getLogger().warning(file + " is written anew for this change, the old one is kept as " + SafeFile.copy(f, now, "edited").getName());
            }
            SafeFile.write(f, text);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(file + " has an error, correct it first. The change was not made: " + e.getMessage());
            return false;
        }
        plugin.apply();
        return true;
    }

    /** One setting of one of the goods. */
    public boolean goods(boolean season, String key, String setting, Object value) {
        String file = season ? "season.yml" : "items.yml";
        Map<String, Object> all = new LinkedHashMap<>();
        try {
            YamlConfiguration y = SafeFile.parse(Files.readAllBytes(new File(plugin.getDataFolder(), file).toPath()));
            ConfigurationSection s = y.getConfigurationSection("items." + key);
            if (s != null) {
                all.putAll(s.getValues(false));
            } else if (y.get("items." + key) != null) {
                all.put("price", y.get("items." + key));
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(file + " has an error, correct it first. The change was not made: " + e.getMessage());
            return false;
        }
        if (value == null) {
            all.remove(setting);
        } else {
            all.put(setting, value);
        }
        return set(file, all, "items", key);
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
