package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.core.Rules;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.util.Values;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** The settings of one kit, kits/NAME.yml. Immutable; the items are in {@link #version}. */
public final class Kit {

    /** How a bundle with this kit looks and whether it is sold. Empty = as in config.yml. */
    public static final class Bundle {
        public final boolean sell;
        public final double price;
        public final String name;
        public final String color;
        public final String badge;
        public final List<String> lore;
        public final String material;

        Bundle(Values v, ConfigurationSection y) {
            sell = v.flag("bundle.sell", false);
            price = Math.max(0, v.number("bundle.price", 0));
            name = y.getString("bundle.name", "");
            color = y.getString("bundle.color", "");
            badge = y.getString("bundle.badge", "");
            lore = y.getStringList("bundle.lore");
            material = y.getString("bundle.material", "");
        }
    }

    public final String id;
    /** Raw text, empty = the id. */
    public final String name;
    public final List<String> description;
    public final String category;
    public final String icon;
    public final int order;
    public final boolean enabled;
    /** Null = everybody may have it. */
    public final String permission;
    /** Any of these will do as well: names another plugin had for it. */
    public final List<String> permissions;
    public final boolean hidden;
    public final Rules rules;
    public final boolean firstJoin;
    public final double price;
    public final String currency;
    public final List<String> worlds;
    /** Seconds somebody must have played. */
    public final long playtime;
    public final boolean equip;
    public final List<String> commands;
    public final String message;
    public final String title;
    public final String subtitle;
    public final String sound;
    public final Bundle bundle;
    /** Null while the items could not be read. */
    public final Version version;

    /** @param v takes what is wrong in the file */
    Kit(String id, ConfigurationSection y, Values v, Version version) {
        this.id = id;
        this.version = version;
        name = y.getString("name", "");
        description = y.getStringList("description");
        category = y.getString("category", "other");
        icon = y.getString("icon", "");
        order = v.whole("order", 100);
        enabled = v.flag("enabled", true);
        Object p = y.get("permission");
        permission = Boolean.FALSE.equals(p) ? null : p == null || Boolean.TRUE.equals(p) || String.valueOf(p).trim().isEmpty() ? "kitfy.kit." + id : String.valueOf(p).trim();
        permissions = y.getStringList("permissions");
        hidden = v.flag("hidden", false);
        rules = new Rules(id, span(v, y, "cooldown") * 1000, v.flag("one-time", false), Math.max(0, v.whole("limit.count", 0)), span(v, y, "limit.period") * 1000);
        firstJoin = v.flag("first-join", false);
        price = Math.max(0, v.number("price", 0));
        String c = y.getString("currency", "").trim().toLowerCase(Locale.ROOT);
        currency = c.equals("default") ? "" : c;
        worlds = y.getStringList("worlds");
        playtime = span(v, y, "playtime");
        equip = v.flag("auto-equip", true);
        commands = y.getStringList("commands");
        message = y.getString("message", "");
        title = y.getString("title", "");
        subtitle = y.getString("subtitle", "");
        sound = y.getString("sound", "");
        bundle = new Bundle(v, y);
    }

    private static long span(Values v, ConfigurationSection y, String key) {
        Object raw = y.get(key);
        long out = raw == null ? 0 : Span.seconds(raw);
        if (out < 0) {
            v.bad(key, raw, "is not a time like 30m, 16h or 1d 4h, it is 0 now");
        }
        return Math.max(0, out);
    }

    public static boolean validId(String id) {
        return id.matches("[a-z0-9_+-]{1,32}");
    }

    public boolean may(Player p) {
        if (permission == null || p.hasPermission(permission) || p.hasPermission("kitfy.kit.*")) {
            return true;
        }
        return permissions.stream().anyMatch(p::hasPermission);
    }
}
