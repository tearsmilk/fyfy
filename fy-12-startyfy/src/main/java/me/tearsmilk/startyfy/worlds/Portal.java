package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.axe.Box;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** A portal of the owner. Never changes, a change makes a new one. */
final class Portal {

    /** For the menu; any other particle of the server can be typed. */
    static final List<String> LOOKS = Collections.unmodifiableList(Arrays.asList("portal", "end_rod", "flame", "soul_fire_flame", "witch", "happy_villager", "cloud", "enchant", "none"));

    final String name;
    /** As the server calls it. */
    final String world;
    final Box box;
    /** "world NAME", "warp NAME", "place world;x;y;z;yaw;pitch", or "" = not said yet. */
    final String to;
    final boolean permission;
    final double price;
    final long cooldown;
    final String look;

    Portal(String name, String world, Box box, String to, boolean permission, double price, long cooldown, String look) {
        this.name = name;
        this.world = world;
        this.box = box;
        this.to = to;
        this.permission = permission;
        this.price = price;
        this.cooldown = cooldown;
        this.look = look;
    }

    /** world, warp, place or "". */
    String way() {
        return to.isEmpty() ? "" : to.substring(0, to.indexOf(' '));
    }

    String goal() {
        return to.isEmpty() ? "" : to.substring(to.indexOf(' ') + 1);
    }

    Portal to(String next) {
        return new Portal(name, world, box, next, permission, price, cooldown, look);
    }

    Portal at(String otherWorld, Box other) {
        return new Portal(name, otherWorld, other, to, permission, price, cooldown, look);
    }

    /**
     * @param known whether the server has this particle
     * @return null = there is no such setting or the value makes no sense
     */
    Portal with(String key, String value, Predicate<String> known) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (key.equals("permission")) {
            return !v.equals("on") && !v.equals("off") ? null : new Portal(name, world, box, to, v.equals("on"), price, cooldown, look);
        }
        if (key.equals("particle")) {
            return !v.equals("none") && !known.test(v) ? null : new Portal(name, world, box, to, permission, price, cooldown, v);
        }
        double n = v.equals("none") ? 0 : number(v);
        if (key.equals("price") && n >= 0 && n <= 1e12) {
            return new Portal(name, world, box, to, permission, n, cooldown, look);
        }
        return key.equals("cooldown") && n >= 0 && n <= 1e9 ? new Portal(name, world, box, to, permission, price, (long) n, look) : null;
    }

    private static double number(String s) {
        try {
            return Double.parseDouble(s.replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    void write(ConfigurationSection c) {
        c.set("world", world);
        c.set("from", box.x1 + " " + box.y1 + " " + box.z1);
        c.set("till", box.x2 + " " + box.y2 + " " + box.z2);
        c.set("to", to);
        c.set("permission", permission);
        c.set("price", price);
        c.set("cooldown", cooldown);
        c.set("particle", look);
    }

    /** null = it cannot be understood. */
    static Portal read(String name, ConfigurationSection c) {
        int[] a = c == null ? null : three(c.getString("from"));
        int[] b = c == null ? null : three(c.getString("till"));
        String to = c == null ? null : c.getString("to", "");
        if (a == null || b == null || c.getString("world") == null || !to.isEmpty() && !to.matches("(?s)(world|warp|place) .+")) {
            return null;
        }
        return new Portal(name, c.getString("world"), new Box(a[0], a[1], a[2], b[0], b[1], b[2]), to, c.getBoolean("permission"), Math.max(0, c.getDouble("price")),
                Math.max(0, c.getLong("cooldown")), c.getString("particle", "portal").toLowerCase(Locale.ROOT));
    }

    static int[] three(String text) {
        String[] p = text == null ? new String[0] : text.trim().split(" +");
        if (p.length != 3) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
