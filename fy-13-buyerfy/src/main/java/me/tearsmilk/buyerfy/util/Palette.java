package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The colours of config.yml (style.palette). Texts name them: {#accent}price, or &lt;gradient:{#title}:{#title-end}&gt;. */
public final class Palette {

    private static final Pattern NAME = Pattern.compile("\\{#([a-z0-9-]+)}");
    private static final Pattern GRADIENT = Pattern.compile("<gradient:[^>]*>");
    private static volatile Map<String, String> colors = Collections.emptyMap();

    private Palette() {}

    /** @param bundled the palette of the jar, for names the owner does not have */
    public static void load(ConfigurationSection own, ConfigurationSection bundled, List<String> problems) {
        Map<String, String> out = new LinkedHashMap<>();
        for (ConfigurationSection s : new ConfigurationSection[] {bundled, own}) {
            if (s == null) {
                continue;
            }
            for (String key : s.getKeys(false)) {
                String hex = String.valueOf(s.get(key)).trim().replace("&", "");
                hex = hex.startsWith("#") ? hex : "#" + hex;
                if (hex.matches("#[0-9A-Fa-f]{6}")) {
                    out.put(key.toLowerCase(Locale.ROOT), hex);
                } else {
                    problems.add("config.yml, style.palette, " + key + ": \"" + s.get(key) + "\" is not a colour like \"#7CC7FF\" in quotes");
                }
            }
        }
        colors = out;
    }

    public static Map<String, String> colors() {
        return new HashMap<>(colors);
    }

    private static volatile String buyer = "Скупщик";

    /** buyer-name of config.yml: the word {buyer} in every text. */
    public static void buyer(String name) {
        buyer = name == null || name.isEmpty() ? "Скупщик" : name;
    }

    /** Names become colour codes; a name nobody knows stays as it is, so that it is seen. {buyer} becomes the name of the buyer. */
    public static String apply(String text) {
        if (text != null && text.contains("{buyer}")) {
            text = text.replace("{buyer}", buyer);
        }
        if (text == null || !text.contains("{#")) {
            return text;
        }
        Matcher g = GRADIENT.matcher(text);
        StringBuffer out = new StringBuffer();
        while (g.find()) {
            g.appendReplacement(out, Matcher.quoteReplacement(replace(g.group(), "")));
        }
        return replace(g.appendTail(out).toString(), "&");
    }

    private static String replace(String text, String before) {
        Matcher m = NAME.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String hex = colors.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(hex == null ? m.group() : before + hex));
        }
        return m.appendTail(out).toString();
    }
}
