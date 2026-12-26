package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.gui.Pages;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Records;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** /home, /sethome, /delhome, /homes. */
final class Homes {

    static final String OTHERS = "startyfy.homes.others";

    private final StartyFyPlugin plugin;
    private final BaseModule base;
    private final Records all;
    private final HomesView view;

    Homes(StartyFyPlugin plugin, BaseModule base) throws IOException {
        this.plugin = plugin;
        this.base = base;
        this.view = new HomesView(plugin);
        all = new Records(new File(plugin.getDataFolder(), "data/homes.txt"),
                key -> plugin.getLogger().warning("data/homes.txt: a wrong line for " + key));
    }

    void move(UUID from, UUID to) throws IOException {
        all.move(from, to);
    }

    /** name -> place */
    private Map<String, String> of(UUID id) {
        Map<String, String> out = new TreeMap<>();
        all.look(id).forEach((name, f) -> out.put(name, f.length > 0 ? f[0] : ""));
        return out;
    }

    private void write(UUID id, String name) {
        plugin.io(() -> {
            try {
                all.write(id, name);
            } catch (IOException e) {
                plugin.trouble("data/homes.txt", e);
            }
        });
    }

    int count(UUID id) {
        return of(id).size();
    }

    /** The biggest N of startyfy.homes.N, else the number of the settings. */
    int max(Player p) {
        int max = base.homesDefault;
        for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
            String n = i.getPermission().toLowerCase(Locale.ROOT);
            if (i.getValue() && n.startsWith("startyfy.homes.")) {
                if (n.endsWith(".unlimited")) {
                    return Integer.MAX_VALUE;
                }
                try {
                    max = Math.max(max, Integer.parseInt(n.substring(15)));
                } catch (NumberFormatException ignored) {
                    // some other word
                }
            }
        }
        return p.hasPermission("startyfy.homes.unlimited") ? Integer.MAX_VALUE : max;
    }

    Collection<String> words(CommandSender s, String[] args) {
        return s instanceof Player && args.length == 1 ? of(((Player) s).getUniqueId()).keySet() : Collections.emptyList();
    }

    void set(Player p, String[] args) {
        String name = args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
        if (!name.matches("[\\p{L}\\p{N}_-]{1,20}")) {
            plugin.messages().send(p, "home.bad-name");
            return;
        }
        Map<String, String> mine = of(p.getUniqueId());
        int max = max(p);
        if (!mine.containsKey(name) && mine.size() >= max) {
            plugin.messages().send(p, "home.too-many", "max", String.valueOf(max));
            return;
        }
        if (!plugin.lands().mayBuild(p, p.getLocation()) && !p.hasPermission("startyfy.homes.anywhere")) {
            plugin.messages().send(p, "home.foreign");
            return;
        }
        all.of(p.getUniqueId()).put(name, new String[] {Spot.write(p.getLocation())});
        write(p.getUniqueId(), name);
        plugin.messages().send(p, "home.set", "home", name);
    }

    void delete(Player p, String[] args) {
        delete(p, args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT));
    }

    private void delete(Player p, String name) {
        if (all.of(p.getUniqueId()).remove(name) == null) {
            plugin.messages().send(p, "home.none", "home", Messages.literal(name));
            return;
        }
        write(p.getUniqueId(), name);
        plugin.messages().send(p, "home.deleted", "home", name);
    }

    void go(Player p, String[] args) {
        Map<String, String> mine = of(p.getUniqueId());
        String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : mine.size() == 1 ? mine.keySet().iterator().next() : "home";
        int colon = name.indexOf(':');
        if (colon > 0 && p.hasPermission("startyfy.home.others")) {
            other(p, name.substring(0, colon), name.substring(colon + 1));
        } else if (mine.containsKey(name)) {
            Location to = Spot.read(mine.get(name));
            plugin.travel().go(p, to, () -> plugin.messages().send(p, "home.here", "home", name));
        } else if (args.length == 0 && name.equals("home") && base.homeBed && p.getBedSpawnLocation() != null) {
            plugin.travel().go(p, p.getBedSpawnLocation(), () -> plugin.messages().send(p, "home.here", "home", plugin.messages().raw("home.bed", "")));
        } else if (args.length == 0 && !mine.isEmpty()) {
            menu(p, 0);
        } else {
            plugin.messages().send(p, args.length == 0 ? "home.first" : "home.none", "home", Messages.literal(name));
        }
    }

    /** /home NAME:HOME for admins. */
    private void other(Player p, String owner, String home) {
        OfflinePlayer o = base.known(owner);
        Map<String, String> his = o == null ? Collections.emptyMap() : of(o.getUniqueId());
        if (his.containsKey(home)) {
            plugin.travel().go(p, Spot.read(his.get(home)), () -> plugin.messages().send(p, "home.here", "home", owner + ":" + home));
        } else {
            plugin.messages().send(p, "home.others", "player", Messages.literal(owner), "list", his.isEmpty() ? "-" : String.join(", ", his.keySet()));
        }
    }

    /** /homes, and /homes PLAYER for admins. */
    void menu(Player p, String[] args) {
        if (args.length == 0) {
            menu(p, 0);
        } else if (!p.hasPermission(OTHERS)) {
            plugin.messages().send(p, "command.no-permission", "permission", OTHERS);
        } else {
            OfflinePlayer o = base.known(args[0]);
            if (o == null) {
                plugin.messages().send(p, "base.never-seen", "player", Messages.literal(args[0]));
            } else {
                view.open(p, o, o.getName() == null ? args[0] : o.getName(), of(o.getUniqueId()), 0);
            }
        }
    }

    void menu(Player p, int page) {
        Icons icons = plugin.icons();
        List<Map.Entry<String, String>> list = new ArrayList<>(of(p.getUniqueId()).entrySet());
        int max = max(p);
        Pages pages = new Pages(plugin, p, "homes", list.size(), page, "count", String.valueOf(list.size()),
                "max", max == Integer.MAX_VALUE ? "∞" : String.valueOf(max));
        for (int i = 0; i < pages.here(); i++) {
            Map.Entry<String, String> e = list.get(pages.from() + i);
            Location l = Spot.read(e.getValue());
            String kind = l == null ? "home" : l.getWorld().getEnvironment().name().toLowerCase(Locale.ROOT);
            pages.menu.put(pages.slot(i), icons.text(Icons.look(icons.line("homes", "world-" + kind, "RED_BED"), Material.RED_BED), p, "homes", "home",
                    "home", e.getKey(), "place", Spot.show(e.getValue())), (pl, click) -> {
                if (click.isShiftClick() && click.isRightClick()) {
                    delete(pl, e.getKey());
                    menu(pl, page);
                } else {
                    pl.closeInventory();
                    go(pl, new String[] {e.getKey()});
                }
            });
        }
        Menu m = pages.menu;
        if (list.size() < max) {
            m.put(m.size() - 5, icons.button(p, "homes", "add", Material.LIME_DYE), (pl, click) -> plugin.prompts().ask(pl, "home.type-name", text -> {
                if (text != null) {
                    set(pl, new String[] {text});
                }
            }));
        }
        pages.open(next -> menu(p, next));
        Compat.actionBar(p, "");
    }
}
