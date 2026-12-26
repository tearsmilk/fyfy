package me.tearsmilk.startyfy.holo;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the owner has written. Changed only under its own lock; readers take copies. */
public final class Holo {

    static final String ITEM = "item:";

    final String name;
    private String world;
    private double[] at;
    private final List<List<String>> pages = new ArrayList<>();
    private final List<String> clicks = new ArrayList<>();
    private Displays.Look look = new Displays.Look();
    /** 0 = as in the settings */
    volatile int range;
    /** Seconds until the next page comes by itself; 0 = only by a click. */
    volatile int turn;
    volatile String permission = "";
    /** Grows with every change, so that what stands in the world knows it is old. */
    volatile int version;

    Holo(String name, Location l) {
        this.name = name;
        pages.add(new ArrayList<>());
        move(l);
    }

    /** Lines without a name of their own, for texts above something else. @param at the middle of their upper edge */
    public static Holo above(Location at, List<String> lines) {
        Holo h = new Holo("", at);
        h.page(0, lines);
        return h;
    }

    private Holo(String name) {
        this.name = name;
    }

    synchronized void move(Location l) {
        world = l.getWorld().getName();
        at = new double[] {l.getX(), l.getY(), l.getZ(), l.getYaw()};
        version++;
    }

    /** null while the world is not loaded */
    synchronized Location place() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, at[0], at[1], at[2], (float) at[3], 0);
    }

    synchronized String worldName() {
        return world;
    }

    /** Squared distance to a place in the same world, or a very big number. */
    synchronized double far(Location l) {
        if (l.getWorld() == null || !l.getWorld().getName().equals(world)) {
            return Double.MAX_VALUE;
        }
        double x = l.getX() - at[0];
        double y = l.getY() - at[1];
        double z = l.getZ() - at[2];
        return x * x + y * y + z * z;
    }

    synchronized int pages() {
        return pages.size();
    }

    synchronized List<String> page(int n) {
        return n >= 0 && n < pages.size() ? new ArrayList<>(pages.get(n)) : new ArrayList<>();
    }

    synchronized boolean page(int n, List<String> lines) {
        if (n < 0 || n > pages.size() || n >= 50 || lines.size() > 60) {
            return false;
        }
        if (n == pages.size()) {
            pages.add(new ArrayList<>(lines));
        } else {
            pages.set(n, new ArrayList<>(lines));
        }
        version++;
        return true;
    }

    synchronized boolean removePage(int n) {
        if (n < 0 || n >= pages.size() || pages.size() == 1) {
            return false;
        }
        pages.remove(n);
        version++;
        return true;
    }

    synchronized List<String> clicks() {
        return new ArrayList<>(clicks);
    }

    synchronized void clicks(List<String> next) {
        clicks.clear();
        clicks.addAll(next);
        version++;
    }

    synchronized Displays.Look look() {
        return look;
    }

    /** @return false when the value makes no sense */
    synchronized boolean option(String key, String value) {
        Displays.Look n = new Displays.Look();
        n.scale = look.scale;
        n.background = look.background;
        n.shadow = look.shadow;
        n.seeThrough = look.seeThrough;
        n.turns = look.turns;
        String v = value.toLowerCase(Locale.ROOT);
        try {
            switch (key.toLowerCase(Locale.ROOT)) {
                case "scale":
                    n.scale = Double.parseDouble(v);
                    if (!(n.scale >= .1 && n.scale <= 20)) {
                        return false;
                    }
                    break;
                case "background":
                    n.background = v.equals("none") ? Color.fromRGB(0) : v.equals("default") ? null : Color.fromRGB(Integer.parseInt(v.replace("#", ""), 16));
                    break;
                case "shadow": n.shadow = yes(v); break;
                case "see-through": n.seeThrough = yes(v); break;
                case "turns": n.turns = yes(v); break;
                case "range":
                    int r = Integer.parseInt(v);
                    if (r < 0 || r > 128) {
                        return false;
                    }
                    range = r;
                    break;
                case "next-page":
                    int t = Integer.parseInt(v);
                    if (t < 0 || t > 3600) {
                        return false;
                    }
                    turn = t;
                    break;
                case "permission": permission = v.equals("none") ? "" : value; break;
                default: return false;
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        look = n;
        version++;
        return true;
    }

    private static boolean yes(String v) {
        if (v.equals("true") || v.equals("yes")) {
            return true;
        }
        if (v.equals("false") || v.equals("no")) {
            return false;
        }
        throw new IllegalArgumentException(v);
    }

    synchronized String option(String key) {
        switch (key) {
            case "scale": return String.valueOf(look.scale);
            case "background": return look.background == null ? "default" : look.background.asRGB() == 0 ? "none" : String.format(Locale.ROOT, "#%06X", look.background.asRGB());
            case "shadow": return String.valueOf(look.shadow);
            case "see-through": return String.valueOf(look.seeThrough);
            case "turns": return String.valueOf(look.turns);
            case "range": return String.valueOf(range);
            case "next-page": return String.valueOf(turn);
            case "permission": return permission.isEmpty() ? "none" : permission;
            default: return null;
        }
    }

    static final String[] OPTIONS = {"scale", "background", "shadow", "see-through", "turns", "range", "next-page", "permission"};

    synchronized Holo copy(String newName, Location l) {
        Holo h = new Holo(newName);
        pages.forEach(p -> h.pages.add(new ArrayList<>(p)));
        h.clicks.addAll(clicks);
        for (String o : OPTIONS) {
            h.option(o, option(o));
        }
        h.move(l);
        return h;
    }

    // ---------------------------------------------------------------- the file

    synchronized void write(ConfigurationSection s) {
        s.set("world", world);
        s.set("at", at[0] + " " + at[1] + " " + at[2] + " " + at[3]);
        for (int i = 0; i < pages.size(); i++) {
            s.set("pages." + (i + 1), pages.get(i));
        }
        s.set("clicks", clicks.isEmpty() ? null : clicks);
        Holo usual = new Holo("");
        for (String o : OPTIONS) {
            if (!option(o).equals(usual.option(o))) {
                s.set("options." + o, option(o));
            }
        }
    }

    static Holo read(String name, ConfigurationSection s) {
        Holo h = new Holo(name);
        h.world = java.util.Objects.requireNonNull(s.getString("world"), "world");
        String[] p = s.getString("at", "").split(" ");
        h.at = new double[] {Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), p.length > 3 ? Double.parseDouble(p[3]) : 0};
        for (int i = 1; s.isList("pages." + i); i++) {
            h.pages.add(new ArrayList<>(s.getStringList("pages." + i)));
        }
        if (h.pages.isEmpty()) {
            h.pages.add(new ArrayList<>());
        }
        h.clicks.addAll(s.getStringList("clicks"));
        for (String o : OPTIONS) {
            if (s.getString("options." + o) != null) {
                h.option(o, s.getString("options." + o));
            }
        }
        return h;
    }
}
