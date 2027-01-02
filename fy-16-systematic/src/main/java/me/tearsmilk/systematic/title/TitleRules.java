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

    /** @param display the name as it is shown: in a gradient */
    public record Rarity(String id, String name, String color, int order, String display) {}

    /**
     * @param text    as the file has it
     * @param display as it is shown: a gradient from its colour to a lighter one, unless the file says otherwise
     */
    public record Title(String id, String text, Rarity rarity, String date, String display) {}

    private static final java.util.regex.Pattern HEX = java.util.regex.Pattern.compile("#[0-9A-Fa-f]{6}");
    /** "&#RRGGBBtext" with no other colour in it: an entry of the first version. */
    private static final java.util.regex.Pattern ONE = java.util.regex.Pattern.compile("&(#[0-9A-Fa-f]{6})([^&<§]*)");

    /** A quarter of the way to white. */
    static String lighter(String hex) {
        int rgb = Integer.parseInt(hex.substring(1), 16);
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        r += (255 - r) / 4;
        g += (255 - g) / 4;
        b += (255 - b) / 4;
        return String.format("#%02X%02X%02X", r, g, b);
    }

    /** The text in a gradient: [from, to], from a colour to its lighter shade, or as it is. */
    static String gradient(String text, List<String> both, String color) {
        if (both != null && both.size() == 2 && HEX.matcher(both.get(0)).matches() && HEX.matcher(both.get(1)).matches()) {
            return "<gradient:" + both.get(0) + ":" + both.get(1) + ">" + text + "</gradient>";
        }
        if (color != null && HEX.matcher(color).matches()) {
            return "<gradient:" + color + ":" + lighter(color) + ">" + text + "</gradient>";
        }
        java.util.regex.Matcher one = ONE.matcher(text);
        if (one.matches() && !one.group(2).isEmpty()) {
            return "<gradient:" + one.group(1) + ":" + lighter(one.group(1)) + ">" + one.group(2) + "</gradient>";
        }
        return text;
    }

    static final Rarity NONE = new Rarity("", "?", "#9AA4B2", 0, "?");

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
                String name = s.getString("name", key);
                rarities.put(key.toLowerCase(Locale.ROOT), new Rarity(key.toLowerCase(Locale.ROOT), name, color, s.getInt("order", 0), gradient(name, s.getStringList("gradient"), color)));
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
            String text = s.getString("text", key);
            String color = s.getString("color", null);
            if (color != null && !HEX.matcher(color).matches()) {
                problems.add("mechanics/titles.yml, titles." + key + ": \"" + color + "\" is not a colour like \"#3FD8F0\"");
                color = null;
            }
            titles.put(id, new Title(id, text, rarity, s.getString("date", ""), gradient(text, s.getStringList("gradient"), color)));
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
