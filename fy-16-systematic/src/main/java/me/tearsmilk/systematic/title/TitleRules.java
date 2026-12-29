package me.tearsmilk.systematic.title;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** mechanics/titles.yml. No Bukkit apart from reading. */
public final class TitleRules {

    public record Rarity(String id, String name, String color, int order) {}

    public record Title(String id, String text, Rarity rarity, String date) {}

    static final Rarity NONE = new Rarity("", "?", "#9AA4B2", 0);

    private final Map<String, Rarity> rarities = new LinkedHashMap<>();
    private final Map<String, Title> titles = new LinkedHashMap<>();

    public TitleRules(ConfigurationSection c, List<String> problems) {
        ConfigurationSection r = c == null ? null : c.getConfigurationSection("rarities");
        for (String key : r == null ? List.<String>of() : r.getKeys(false)) {
            ConfigurationSection s = r.getConfigurationSection(key);
            if (s != null) {
                String color = s.getString("color", "#9AA4B2");
                if (!color.matches("#[0-9A-Fa-f]{6}")) {
                    problems.add("mechanics/titles.yml, rarities." + key + ": \"" + color + "\" is not a colour like \"#3FD8F0\"");
                    color = "#9AA4B2";
                }
                rarities.put(key.toLowerCase(Locale.ROOT), new Rarity(key.toLowerCase(Locale.ROOT), s.getString("name", key), color, s.getInt("order", 0)));
            }
        }
        ConfigurationSection t = c == null ? null : c.getConfigurationSection("titles");
        for (String key : t == null ? List.<String>of() : t.getKeys(false)) {
            ConfigurationSection s = t.getConfigurationSection(key);
            String id = key.toLowerCase(Locale.ROOT);
            if (s == null || !id.matches("[a-z0-9_-]{1,32}")) {
                problems.add("mechanics/titles.yml, titles." + key + ": the id may have a-z, 0-9, _ and -, and needs text, rarity and date");
                continue;
            }
            Rarity rarity = rarities.get(s.getString("rarity", "").toLowerCase(Locale.ROOT));
            if (rarity == null) {
                problems.add("mechanics/titles.yml, titles." + key + ": there is no rarity \"" + s.getString("rarity", "") + "\"");
                rarity = NONE;
            }
            titles.put(id, new Title(id, s.getString("text", key), rarity, s.getString("date", "")));
        }
    }

    /** Null when there is no such title (any more). */
    public Title get(String id) {
        return id == null ? null : titles.get(id.toLowerCase(Locale.ROOT));
    }

    public List<String> ids() {
        return Collections.unmodifiableList(new ArrayList<>(titles.keySet()));
    }
}
