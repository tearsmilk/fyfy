package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.base.Spot;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.select.Selections;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /world portal and /world link, for admins. On the thread of the sender. */
final class PortalCommands {

    private static final List<String> WORDS = Arrays.asList("list", "create", "delete", "set", "tp", "wand", "menu");
    private static final List<String> KEYS = Arrays.asList("to", "place", "permission", "price", "cooldown", "particle");
    private static final int LONGEST = 64;

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final Portals portals;
    private final PortalMenu menu;
    private Selections selections;

    PortalCommands(WorldsModule worlds, StartyFyPlugin plugin, Portals portals) {
        this.worlds = worlds;
        this.plugin = plugin;
        this.portals = portals;
        this.menu = new PortalMenu(worlds, plugin, portals, this);
    }

    void start() {
        selections = Selections.hold(plugin, this);
    }

    void stop() {
        if (selections != null) {
            selections.drop(this);
            selections = null;
        }
    }

    PortalMenu menu() {
        return menu;
    }

    private void tell(CommandSender s, String key, String... values) {
        plugin.messages().send(s, key, values);
    }

    private static String need(String[] a, int i) {
        if (a.length <= i) {
            throw new Commands.Usage();
        }
        return a[i];
    }

    private static String rest(String[] a, int from) {
        need(a, from);
        return String.join(" ", Arrays.copyOfRange(a, from, a.length));
    }

    private static Player player(CommandSender s) {
        if (!(s instanceof Player)) {
            throw new Commands.Usage();
        }
        return (Player) s;
    }

    /** @param word portal or link */
    void run(CommandSender s, String word, String[] a) {
        if (word.equals("link")) {
            link(s, a);
            return;
        }
        String what = a.length == 0 ? s instanceof Player ? "menu" : "list" : a[0].toLowerCase(Locale.ROOT);
        switch (what) {
            case "menu":
                menu.list(player(s), 0);
                return;
            case "list":
                list(s);
                return;
            case "wand":
                Player w = player(s);
                w.getInventory().addItem(selections.wand(w, "WOODEN_AXE")).values().forEach(i -> w.getWorld().dropItem(w.getLocation(), i));
                tell(s, "portal.wand");
                return;
            case "create":
                create(player(s), need(a, 1).toLowerCase(Locale.ROOT), a.length > 2 ? rest(a, 2) : null);
                return;
            case "delete":
            case "tp":
            case "set":
                Portal p = portals.all().get(need(a, 1).toLowerCase(Locale.ROOT));
                if (p == null) {
                    tell(s, "portal.unknown", "portal", Messages.literal(a[1]));
                } else if (what.equals("set")) {
                    set(s, p, need(a, 2).toLowerCase(Locale.ROOT), a.length > 3 ? rest(a, 3) : "");
                } else if (what.equals("delete")) {
                    portals.remove(p);
                    tell(s, "portal.deleted", "portal", p.name);
                } else {
                    tp(player(s), p);
                }
                return;
            default:
                throw new Commands.Usage();
        }
    }

    private void list(CommandSender s) {
        if (portals.all().isEmpty()) {
            tell(s, "portal.none");
            return;
        }
        tell(s, "portal.list-head");
        for (Portal p : portals.all().values()) {
            tell(s, "portal.list-line", "portal", p.name, "place", where(p), "to", goal(p));
        }
    }

    String where(Portal p) {
        return p.box.x1 + " " + p.box.y1 + " " + p.box.z1 + ", " + Messages.literal(p.world);
    }

    /** Where it leads, for people. */
    String goal(Portal p) {
        switch (p.way()) {
            case "world":
                Realm r = worlds.get(p.goal());
                return plugin.messages().raw("portal.to.world", "{name}").replace("{name}", r == null ? Messages.literal(p.goal()) : r.alias());
            case "warp":
                return plugin.messages().raw("portal.to.warp", "{name}").replace("{name}", Messages.literal(p.goal()));
            case "place":
                return plugin.messages().raw("portal.to.place", "{name}").replace("{name}", Messages.literal(Spot.show(p.goal())));
            default:
                return plugin.messages().raw("portal.to.nothing", "-");
        }
    }

    private void tp(Player p, Portal portal) {
        World w = org.bukkit.Bukkit.getWorld(portal.world);
        if (w == null) {
            tell(p, "worlds.not-loaded", "world", Messages.literal(portal.world));
            return;
        }
        Box b = portal.box; // in front of it, not inside: it would take him away
        Location at = new Location(w, (b.x1 + b.x2 + 1) / 2D, b.y1, (b.z1 + b.z2 + 1) / 2D);
        at.add(b.width() >= b.length() ? 0 : b.width() / 2D + 1.5, 0, b.width() >= b.length() ? b.length() / 2D + 1.5 : 0);
        plugin.travel().go(p, at, null);
    }

    // ---------------------------------------------------------------- making one

    void create(Player p, String name, String to) {
        if (!WorldsModule.NAME.matcher(name).matches()) {
            tell(p, "portal.bad-name");
        } else if (portals.all().containsKey(name)) {
            tell(p, "portal.exists", "portal", name);
        } else {
            Box b = box(p);
            String way = to == null ? "" : way(p, to);
            if (b != null && way != null) {
                portals.put(new Portal(name, p.getWorld().getName(), b, way, false, 0, 0, "portal"));
                selections.clear(p);
                selections.outline(p, b, org.bukkit.Color.AQUA);
                tell(p, way.isEmpty() ? "portal.created-empty" : "portal.created", "portal", name);
            }
        }
    }

    /** Two marked corners, else the frame he looks at. Tells what is missing. */
    private Box box(Player p) {
        Box b = selections.box(p);
        if (b == null) {
            Frame f = looked(p);
            if (f == null) {
                tell(p, "portal.no-frame");
                return null;
            }
            return f.inside;
        }
        if (Math.max(b.width(), Math.max(b.height(), b.length())) > LONGEST) {
            tell(p, "portal.too-large", "max", String.valueOf(LONGEST));
            return null;
        }
        return b;
    }

    private static Frame looked(Player p) {
        World w = p.getWorld();
        Frame.Ground g = new Frame.Ground() {
            @Override
            public boolean wall(int x, int y, int z) {
                Block b = w.getBlockAt(x, y, z);
                return !b.isPassable() && b.getType().isSolid();
            }

            @Override
            public boolean free(int x, int y, int z) {
                return w.getBlockAt(x, y, z).isPassable();
            }
        };
        for (Block b : p.getLineOfSight(null, 12)) {
            Frame f = Frame.find(g, b.getX(), b.getY(), b.getZ(), 1, 2);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    /** "world NAME", "warp NAME", "here" or a bare name -> as it is kept. null = nonsense, he is told. */
    private String way(CommandSender s, String typed) {
        String[] t = typed.trim().split(" +", 2);
        String kind = t[0].toLowerCase(Locale.ROOT);
        if (kind.equals("here") && s instanceof Player) {
            return "place " + Spot.write(((Player) s).getLocation());
        }
        boolean said = t.length == 2 && (kind.equals("world") || kind.equals("warp"));
        String name = said ? t[1].trim() : typed.trim();
        if (!said || kind.equals("world")) {
            Realm r = worlds.get(name);
            if (r != null) {
                return "world " + r.name;
            }
        }
        if ((!said || kind.equals("warp")) && plugin.warp(name) != null) {
            return "warp " + name.toLowerCase(Locale.ROOT);
        }
        tell(s, "portal.bad-target", "to", Messages.literal(name));
        return null;
    }

    boolean set(CommandSender s, Portal p, String key, String value) {
        Portal next;
        if (key.equals("to")) {
            String way = value.isEmpty() ? null : way(s, value);
            next = way == null ? null : p.to(way);
            if (value.isEmpty()) {
                throw new Commands.Usage();
            }
        } else if (key.equals("place")) {
            Box b = box(player(s));
            next = b == null ? null : p.at(player(s).getWorld().getName(), b);
        } else {
            next = p.with(key, value, look -> Portals.particle(look) != null);
            if (next == null) {
                tell(s, KEYS.contains(key) ? "portal.bad-value" : "portal.bad-key", "value", Messages.literal(value), "key", Messages.literal(key), "keys", String.join(", ", KEYS));
            }
        }
        if (next == null) {
            return false;
        }
        portals.put(next);
        tell(s, "portal.changed", "portal", p.name);
        return true;
    }

    // ---------------------------------------------------------------- links

    /** /world link [world [other|none|auto [nether|end]]] */
    private void link(CommandSender s, String[] a) {
        if (a.length < 2) {
            if (a.length == 1 && worlds.get(a[0]) == null) {
                tell(s, "worlds.unknown", "world", Messages.literal(a[0]));
                return;
            }
            tell(s, "link.head");
            for (String name : new java.util.TreeSet<>(names())) {
                if ((a.length == 0 || worlds.get(a[0]).name.equals(name)) && portals.passage().view.side(name) == Links.Side.NORMAL) {
                    tell(s, "link.line", "world", name, "nether", pair(name, Links.Side.NETHER), "end", pair(name, Links.Side.END));
                }
            }
            return;
        }
        Realm from = worlds.get(a[0]);
        String typed = a[1].toLowerCase(Locale.ROOT);
        boolean word = typed.equals("none") || typed.equals("auto");
        Realm to = word ? null : worlds.get(a[1]);
        if (from == null || to == null && !word) {
            tell(s, "worlds.unknown", "world", Messages.literal(from == null ? a[0] : a[1]));
            return;
        }
        Links.Side side = a.length > 2 ? a[2].equalsIgnoreCase("nether") ? Links.Side.NETHER : a[2].equalsIgnoreCase("end") ? Links.Side.END : null
                : to == null ? null : portals.passage().side(to);
        if (side == null || side == Links.Side.NORMAL && a.length > 2) {
            throw new Commands.Usage();
        }
        link(s, from, to, typed, side);
    }

    void link(CommandSender s, Realm from, Realm to, String typed, Links.Side side) {
        if (portals.passage().side(from) != Links.Side.NORMAL || side == Links.Side.NORMAL || to != null && portals.passage().side(to) != side) {
            tell(s, "link.wrong", "world", from.name, "to", to == null ? typed : to.name);
            return;
        }
        portals.links().set(from.name, side, to != null ? to.name : typed.equals("none") ? Links.NONE : null);
        portals.save();
        tell(s, "link.done", "world", from.name, "nether", pair(from.name, Links.Side.NETHER), "end", pair(from.name, Links.Side.END));
    }

    /** For people: the world, "closed" or "as the server does". */
    String pair(String name, Links.Side side) {
        String to = portals.links().pair(portals.passage().view, name, side);
        return to == null ? plugin.messages().raw("link.server", "-") : to.equals(Links.NONE) ? plugin.messages().raw("link.no", "-") : to;
    }

    List<String> names() {
        List<String> out = new ArrayList<>();
        portals.passage().view.names().forEach(out::add);
        return out;
    }

    /** @param a everything behind /world portal or /world link */
    List<String> complete(String word, String[] a) {
        if (word.equals("link")) {
            if (a.length == 2) {
                List<String> out = new ArrayList<>(names());
                out.addAll(Arrays.asList("none", "auto"));
                return out;
            }
            return a.length == 1 ? names() : a.length == 3 ? Arrays.asList("nether", "end") : Collections.emptyList();
        }
        if (a.length == 1) {
            return WORDS;
        }
        String what = a[0].toLowerCase(Locale.ROOT);
        boolean set = what.equals("set");
        if (a.length == 2) {
            return set || what.equals("delete") || what.equals("tp") ? new ArrayList<>(portals.all().keySet()) : Collections.emptyList();
        }
        if (set && a.length == 3) {
            return KEYS;
        }
        String key = set ? a[2].toLowerCase(Locale.ROOT) : what.equals("create") ? "to" : "";
        int n = a.length - (set ? 3 : 2);
        if (key.equals("to")) {
            return n == 1 ? Arrays.asList("world", "warp", "here") : n == 2 && a[a.length - 2].equalsIgnoreCase("world") ? names() : Collections.emptyList();
        }
        return n != 1 ? Collections.emptyList() : key.equals("permission") ? Arrays.asList("on", "off") : key.equals("particle") ? Portal.LOOKS : Collections.emptyList();
    }
}
