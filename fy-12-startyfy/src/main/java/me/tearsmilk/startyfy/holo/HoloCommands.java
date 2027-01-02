package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Items;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /holo */
final class HoloCommands {

    private static final List<String> WORDS = Arrays.asList("menu", "create", "delete", "list", "edit", "add", "set", "insert", "remove", "item", "page", "click",
            "option", "here", "up", "down", "tp", "copy");

    private final HoloModule holos;
    private final StartyFyPlugin plugin;
    private final HoloMenu menu;

    HoloCommands(HoloModule holos, StartyFyPlugin plugin) {
        this.holos = holos;
        this.plugin = plugin;
        this.menu = new HoloMenu(holos, plugin, this);
    }

    void register() {
        holos.cmd("holo", "hologram").player(this::run).complete(this::words);
    }

    private void tell(Player p, String key, String... values) {
        plugin.messages().send(p, key, values);
    }

    private static String rest(String[] a, int from) {
        if (a.length <= from) {
            throw new Commands.Usage();
        }
        return String.join(" ", Arrays.copyOfRange(a, from, a.length));
    }

    /** Where the player looks from: the middle of the text comes to his eyes. */
    private static Location before(Player p) {
        Location l = p.getEyeLocation();
        l.setYaw(p.getLocation().getYaw() + 180);
        return l.add(p.getLocation().getDirection().setY(0).normalize().multiply(2)).add(0, .5, 0);
    }

    private void run(Player p, String[] a) {
        String word = a.length == 0 ? "menu" : a[0].toLowerCase(Locale.ROOT);
        if (word.equals("menu")) {
            menu.list(p, 0);
            return;
        }
        if (word.equals("list")) {
            tell(p, "holo.list", "names", holos.names().isEmpty() ? "-" : String.join(", ", holos.names()));
            return;
        }
        if (a.length < 2 || !WORDS.contains(word)) {
            throw new Commands.Usage();
        }
        if (word.equals("create")) {
            create(p, a[1], a.length > 2 ? rest(a, 2) : null);
            return;
        }
        Holo h = holos.get(a[1]);
        if (h == null) {
            tell(p, "holo.unknown", "name", Messages.literal(a[1]));
            return;
        }
        switch (word) {
            case "delete": holos.remove(h); tell(p, "holo.deleted", "name", h.name); return;
            case "edit": menu.edit(p, h, 0); return;
            case "here": h.move(before(p)); break;
            case "up": case "down": {
                Location l = h.place();
                if (l == null) {
                    tell(p, "holo.no-world");
                    return;
                }
                h.move(l.add(0, (word.equals("up") ? 1 : -1) * number(p, a, 2, .25), 0));
                break;
            }
            case "tp": {
                Location l = h.place();
                if (l == null) {
                    tell(p, "holo.no-world");
                } else {
                    Compat.teleport(p, l.subtract(0, 1.5, 0));
                }
                return;
            }
            case "copy":
                rest(a, 2);
                if (free(p, a[2])) {
                    holos.add(h.copy(a[2], before(p)));
                    tell(p, "holo.created", "name", a[2]);
                }
                return;
            case "option":
                if (a.length < 4) {
                    StringBuilder b = new StringBuilder();
                    for (String o : Holo.OPTIONS) {
                        b.append(b.length() == 0 ? "" : ", ").append(o).append('=').append(h.option(o));
                    }
                    tell(p, "holo.options", "list", Messages.literal(b.toString()));
                    return;
                }
                if (!h.option(a[2], a[3])) {
                    tell(p, "holo.bad-option", "option", Messages.literal(a[2]), "value", Messages.literal(a[3]));
                    return;
                }
                break;
            case "click": {
                String what = rest(a, 2);
                List<String> c = h.clicks();
                if (what.equalsIgnoreCase("clear")) {
                    c.clear();
                } else {
                    c.add(what);
                }
                h.clicks(c);
                break;
            }
            case "page": page(p, h, rest(a, 2)); return;
            default: lines(p, h, word, a); return;
        }
        done(p, h);
    }

    private double number(Player p, String[] a, int i, double def) {
        try {
            return i < a.length ? Math.max(-50, Math.min(50, Double.parseDouble(a[i].replace(',', '.')))) : def;
        } catch (NumberFormatException e) {
            throw new Commands.Usage();
        }
    }

    void done(Player p, Holo h) {
        holos.save();
        tell(p, "holo.changed", "name", h.name);
    }

    private boolean free(Player p, String name) {
        if (!HoloModule.NAME.matcher(name).matches()) {
            tell(p, "holo.bad-name");
        } else if (holos.get(name) != null) {
            tell(p, "holo.exists", "name", name);
        } else {
            return true;
        }
        return false;
    }

    /** What a new hologram or a new page says until it is written. */
    String firstLine(String name) {
        return plugin.messages().raw("holo.first-line", "{name}").replace("{name}", name);
    }

    boolean create(Player p, String name, String text) {
        if (!free(p, name)) {
            return false;
        }
        Holo h = new Holo(name, before(p));
        h.page(0, Collections.singletonList(text == null ? firstLine(name) : text));
        holos.add(h);
        tell(p, "holo.created", "name", name);
        return true;
    }

    private void page(Player p, Holo h, String what) {
        if (what.equalsIgnoreCase("add")) {
            if (!h.page(h.pages(), Collections.singletonList(firstLine(h.name)))) {
                tell(p, "holo.full");
                return;
            }
        } else if (what.toLowerCase(Locale.ROOT).startsWith("remove ")) {
            if (!h.removePage(index(what.substring(7)))) {
                tell(p, "holo.no-page");
                return;
            }
        } else {
            throw new Commands.Usage();
        }
        done(p, h);
    }

    private static int index(String text) {
        try {
            return Integer.parseInt(text.trim()) - 1;
        } catch (NumberFormatException e) {
            throw new Commands.Usage();
        }
    }

    /** "add NAME [PAGE:]text" and so on; a line is "3" or "2:3" = the third of the second page. */
    private void lines(Player p, Holo h, String word, String[] a) {
        int page = 0;
        int at;
        String text;
        if (word.equals("add") || word.equals("item")) {
            at = -1;
            text = rest(a, 2);
            if (text.matches("\\d+: .*")) {
                page = index(text.substring(0, text.indexOf(':')));
                text = text.substring(text.indexOf(':') + 2);
            }
        } else {
            rest(a, 2);
            String[] n = a[2].split(":", 2);
            page = n.length == 2 ? index(n[0]) : 0;
            at = index(n[n.length - 1]);
            text = word.equals("remove") ? "" : rest(a, 3);
        }
        List<String> l = h.page(page);
        if (page < 0 || page >= h.pages() || at >= l.size() || at < 0 && !word.equals("add") && !word.equals("item")) {
            tell(p, "holo.no-line");
            return;
        }
        switch (word) {
            case "add": l.add(text); break;
            case "item":
                if (text.equalsIgnoreCase("hand")) {
                    Material m = p.getInventory().getItemInMainHand().getType();
                    text = m == Material.AIR ? "" : m.name();
                }
                if (text.isEmpty() || Items.parse(text) == null) {
                    tell(p, "holo.no-item", "item", Messages.literal(text));
                    return;
                }
                l.add(Holo.ITEM + " " + text);
                break;
            case "set": l.set(at, text); break;
            case "insert": l.add(at, text); break;
            default: l.remove(at);
        }
        if (!h.page(page, l)) {
            tell(p, "holo.full");
            return;
        }
        done(p, h);
    }

    private Collection<String> words(CommandSender s, String[] a) {
        if (a.length == 1) {
            return WORDS;
        }
        if (a.length == 2) {
            return a[0].equalsIgnoreCase("create") ? Collections.emptyList() : holos.names();
        }
        Holo h = holos.get(a[1]);
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "option": return a.length == 3 ? Arrays.asList(Holo.OPTIONS) : Arrays.asList("true", "false", "none", "default");
            case "page": return a.length == 3 ? Arrays.asList("add", "remove") : Collections.emptyList();
            case "click": return Arrays.asList("console:", "player:", "clear");
            case "set": case "insert": case "remove": {
                List<String> out = new ArrayList<>();
                for (int i = 1; h != null && a.length == 3 && i <= h.page(0).size(); i++) {
                    out.add(String.valueOf(i));
                }
                if (h != null && a.length == 4 && a[0].equalsIgnoreCase("set")) {
                    try {
                        int n = Integer.parseInt(a[2]) - 1;
                        if (n >= 0 && n < h.page(0).size()) {
                            out.add(h.page(0).get(n)); // the old text comes with Tab, so that one can correct it
                        }
                    } catch (NumberFormatException ignored) {
                        // no help then
                    }
                }
                return out;
            }
            default: return Collections.emptyList();
        }
    }
}
