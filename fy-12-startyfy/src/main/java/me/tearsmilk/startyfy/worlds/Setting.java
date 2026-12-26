package me.tearsmilk.startyfy.worlds;

import org.bukkit.Material;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** What can be set for one world. A setting that is not set leaves the server alone. */
enum Setting {
    ALIAS("NAME_TAG"),
    ICON("ITEM_FRAME"),
    HIDDEN("ENDER_EYE", "on", "off"),
    AUTOLOAD("REPEATER", "on", "off"),
    DIFFICULTY("IRON_SWORD", "peaceful", "easy", "normal", "hard"),
    MODE("DIAMOND_PICKAXE", "survival", "creative", "adventure", "spectator"),
    PVP("DIAMOND_SWORD", "on", "off"),
    MONSTERS("ZOMBIE_HEAD", "on", "off"),
    ANIMALS("WHEAT", "on", "off"),
    HUNGER("COOKED_BEEF", "on", "off"),
    FLIGHT("FEATHER", "on", "off"),
    WEATHER("WATER_BUCKET", "clear", "rain", "thunder"),
    TIME("CLOCK", "day", "noon", "night", "midnight"),
    BORDER("RED_STAINED_GLASS"),
    BORDER_CENTER("RED_WOOL"),
    BORDER_DAMAGE("CACTUS"),
    BORDER_WARNING("REDSTONE_TORCH"),
    RESPAWN("RED_BED"),
    PERMISSION("IRON_DOOR", "on", "off"),
    PRICE("GOLD_INGOT"),
    LIMIT("PLAYER_HEAD"),
    GROUP("CHEST");

    final String icon;
    /** Empty = free text, a number, two numbers or a world. */
    final List<String> choices;

    Setting(String icon, String... choices) {
        this.icon = icon;
        this.choices = choices.length == 0 ? Collections.emptyList() : Collections.unmodifiableList(Arrays.asList(choices));
    }

    String id() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static Setting of(String typed) {
        for (Setting s : values()) {
            if (s.id().equals(typed.toLowerCase(Locale.ROOT).replace('_', '-'))) {
                return s;
            }
        }
        return null;
    }

    /** The value as it is kept, null = it makes no sense. */
    String parse(String typed) {
        String t = typed.trim();
        String low = t.toLowerCase(Locale.ROOT);
        if (!choices.isEmpty()) {
            if (choices.contains("on")) {
                low = low.equals("true") || low.equals("yes") ? "on" : low.equals("false") || low.equals("no") ? "off" : low;
            }
            return choices.contains(low) ? low : null;
        }
        switch (this) {
            case ALIAS:
                return t.isEmpty() || t.length() > 64 ? null : t;
            case GROUP:
                return WorldsModule.NAME.matcher(low).matches() ? low : null;
            case ICON:
                Material m = Material.matchMaterial(t);
                return m == null || !m.isItem() ? null : m.name();
            case BORDER:
                return number(low, 1, 59_999_968);
            case BORDER_DAMAGE:
                return number(low, 0, 1000);
            case PRICE:
                return number(low, 0, 1e12);
            case BORDER_WARNING:
            case LIMIT:
                String n = number(low, this == LIMIT ? 1 : 0, 1_000_000);
                return n == null || n.indexOf('.') >= 0 ? null : n;
            case BORDER_CENTER:
                String[] p = low.split("[ ,;]+");
                String x = p.length == 2 ? number(p[0], -29_999_984, 29_999_984) : null;
                String z = p.length == 2 ? number(p[1], -29_999_984, 29_999_984) : null;
                return x == null || z == null ? null : x + " " + z;
            default:
                return t.isEmpty() ? null : t;
        }
    }

    private static String number(String s, double min, double max) {
        try {
            double d = Double.parseDouble(s.replace(',', '.'));
            if (!(d >= min && d <= max)) {
                return null;
            }
            return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
