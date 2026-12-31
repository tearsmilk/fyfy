package me.tearsmilk.startyfy.custom;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** One file of custom-menus/ as it is written. No server needed. */
final class MenuSpec {

    static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    static final Pattern WORD = Pattern.compile("[a-z0-9_-]{1,32}");

    enum Kind { CHEST, HOPPER, DISPENSER }

    final String id;
    final String title;
    final Kind kind;
    final int size;
    /** Lower case, without the slash; the first one is the name of the command. Empty = opened only from other menus and /menu. */
    final List<String> commands;
    final boolean override;
    final String permission;
    final String deny;
    final String openSound;
    final String closeSound;
    /** Ticks, 0 = never. */
    final int refresh;
    final String fill;
    final String border;
    final List<ItemSpec> items;
    final List<Action> openActions;
    /** At least 1. */
    final int pages;

    private MenuSpec(String id, ConfigurationSection s, Consumer<String> bad) {
        this.id = id;
        this.title = s.getString("title", id);
        String type = s.getString("type", "chest").toLowerCase(Locale.ROOT).trim();
        switch (type) {
            case "hopper":
                kind = Kind.HOPPER;
                size = 5;
                break;
            case "dispenser":
            case "dropper":
                kind = Kind.DISPENSER;
                size = 9;
                break;
            default:
                if (!type.equals("chest")) {
                    bad.accept("type: chest, hopper or dispenser - " + type);
                }
                kind = Kind.CHEST;
                int rows = s.getInt("rows", 3);
                if (rows < 1 || rows > 6) {
                    bad.accept("rows: 1 to 6 - " + rows);
                }
                size = Math.max(1, Math.min(6, rows)) * 9;
                break;
        }
        List<String> words = new ArrayList<>();
        Object c = s.contains("commands") ? s.get("commands") : s.get("command");
        for (String w : Condition.lines(c)) {
            String word = w.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", "");
            if (!WORD.matcher(word).matches()) {
                bad.accept("commands: latin letters, digits, - and _, without spaces - " + w);
            } else if (!words.contains(word)) {
                words.add(word);
            }
        }
        this.commands = Collections.unmodifiableList(words);
        this.override = s.getBoolean("override", false);
        this.permission = s.getString("permission", "").trim();
        this.deny = s.getString("deny-message");
        this.openSound = s.getString("open-sound", "");
        this.closeSound = s.getString("close-sound", "");
        this.refresh = Math.max(0, s.getInt("refresh", 0));
        if (refresh > 0 && refresh < 5) {
            bad.accept("refresh: at least 5 ticks - " + refresh);
        }
        this.fill = blank(s.getString("fill"));
        this.border = blank(s.getString("border"));
        for (String look : new String[] {fill, border}) {
            if (look != null && !ItemSpec.known(look)) {
                bad.accept("unknown material " + look);
            }
        }
        List<ItemSpec> list = new ArrayList<>();
        ConfigurationSection items = s.getConfigurationSection("items");
        if (items != null) {
            for (String key : items.getKeys(false)) {
                ConfigurationSection one = items.getConfigurationSection(key);
                if (one == null) {
                    bad.accept("items." + key + ": not a section with slot, material, name...");
                    continue;
                }
                list.add(ItemSpec.parse(key, one, size, bad));
            }
        }
        this.items = Collections.unmodifiableList(list);
        int most = 1;
        for (ItemSpec i : list) {
            most = Math.max(most, i.page);
        }
        this.pages = most;
        this.openActions = Action.list(s.get("open-actions"), m -> bad.accept("open-actions: " + m));
    }

    private static String blank(String s) {
        return s == null || s.trim().isEmpty() || s.trim().equalsIgnoreCase("none") ? null : s.trim();
    }

    /** @param bad gets every mistake; what can be used is used */
    static MenuSpec parse(String id, ConfigurationSection s, Consumer<String> bad) {
        return new MenuSpec(id, s, bad);
    }

    /** The owner wrote a colour of his own, else the title is plain dark grey. */
    String title(String plainColor) {
        String t = title.trim();
        boolean colored = t.startsWith("&") || t.startsWith("\u00a7") || t.startsWith("<") || t.startsWith("{#");
        return colored ? title : plainColor + title;
    }
}
