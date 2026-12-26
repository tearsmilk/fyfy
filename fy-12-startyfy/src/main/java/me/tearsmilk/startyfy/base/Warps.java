package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Pages;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Times;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.stream.Collectors;

/** /warp, /warps, /setwarp, /delwarp, /editwarp. Kept in data/warps.yml. */
final class Warps {

    /** Never changed, only replaced. */
    static final class Warp {
        final String id;
        final String spot;
        final String title;
        final String about;
        final String icon;
        final boolean permission;
        final double price;
        final long cooldown;

        Warp(String id, String spot, String title, String about, String icon, boolean permission, double price, long cooldown) {
            this.id = id;
            this.spot = spot;
            this.title = title;
            this.about = about;
            this.icon = icon;
            this.permission = permission;
            this.price = price;
            this.cooldown = cooldown;
        }
    }

    private final StartyFyPlugin plugin;
    private final BaseModule base;
    private final DataFile file;
    private final Map<String, Warp> all = new ConcurrentSkipListMap<>();

    Warps(StartyFyPlugin plugin, BaseModule base) {
        this.plugin = plugin;
        this.base = base;
        file = new DataFile(plugin, "warps", this::write);
        YamlConfiguration y = file.read();
        for (String id : y.getKeys(false)) {
            ConfigurationSection s = y.getConfigurationSection(id);
            if (s != null && s.getString("place") != null) {
                all.put(id, new Warp(id, s.getString("place"), s.getString("title", id), s.getString("about", ""), s.getString("icon", "ENDER_PEARL"),
                        s.getBoolean("permission", false), s.getDouble("price", 0), s.getLong("cooldown", 0)));
            }
        }
    }

    /** null = there is none, or its world is not loaded. */
    Location place(String id) {
        Warp w = all.get(id);
        return w == null ? null : Spot.read(w.spot);
    }

    private YamlConfiguration write() {
        YamlConfiguration y = new YamlConfiguration();
        all.forEach((id, w) -> {
            y.set(id + ".place", w.spot);
            y.set(id + ".title", w.title);
            y.set(id + ".about", w.about);
            y.set(id + ".icon", w.icon);
            y.set(id + ".permission", w.permission);
            y.set(id + ".price", w.price);
            y.set(id + ".cooldown", w.cooldown);
        });
        return y;
    }

    int count() {
        return all.size();
    }

    private boolean may(CommandSender s, Warp w) {
        return !w.permission || s.hasPermission("startyfy.warps." + w.id) || s.hasPermission("startyfy.warps.*");
    }

    Collection<String> words(CommandSender s, String[] args) {
        return args.length != 1 ? Collections.emptyList() : all.values().stream().filter(w -> may(s, w)).map(w -> w.id).collect(Collectors.toList());
    }

    Collection<String> editWords(CommandSender s, String[] args) {
        return args.length == 1 ? all.keySet() : args.length == 2 ? Arrays.asList("title", "about", "icon", "permission", "price", "cooldown") : Collections.emptyList();
    }

    void set(Player p, String[] args) {
        String id = args[0].toLowerCase(Locale.ROOT);
        if (!id.matches("[\\p{L}\\p{N}_-]{1,24}")) {
            plugin.messages().send(p, "home.bad-name");
            return;
        }
        Warp old = all.get(id);
        String spot = Spot.write(p.getLocation());
        all.put(id, old == null ? new Warp(id, spot, args[0], "", "ENDER_PEARL", false, 0, 0)
                : new Warp(id, spot, old.title, old.about, old.icon, old.permission, old.price, old.cooldown));
        file.save();
        plugin.messages().send(p, old == null ? "warp.set" : "warp.moved", "warp", id);
    }

    void delete(CommandSender s, String[] args) {
        Warp w = all.remove(args[0].toLowerCase(Locale.ROOT));
        if (w != null) {
            file.save();
        }
        plugin.messages().send(s, w == null ? "warp.none" : "warp.deleted", "warp", Messages.literal(args[0]));
    }

    /** /editwarp NAME title|about|icon|permission|price|cooldown VALUE */
    void edit(CommandSender s, String[] args) {
        Warp w = all.get(args[0].toLowerCase(Locale.ROOT));
        if (w == null) {
            plugin.messages().send(s, "warp.none", "warp", Messages.literal(args[0]));
            return;
        }
        String value = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        String what = args[1].toLowerCase(Locale.ROOT);
        String title = w.title;
        String about = w.about;
        String icon = w.icon;
        boolean permission = w.permission;
        double price = w.price;
        long cooldown = w.cooldown;
        switch (what) {
            case "title":
                title = value;
                break;
            case "about":
                about = value;
                break;
            case "icon":
                if (value.equalsIgnoreCase("hand") && s instanceof Player) {
                    value = ((Player) s).getInventory().getItemInMainHand().getType().name();
                }
                if (Icons.look(value, Material.BARRIER).getType() == Material.BARRIER) {
                    plugin.messages().send(s, "warp.no-icon", "icon", Messages.literal(value));
                    return;
                }
                icon = value;
                break;
            case "permission":
                permission = Arrays.asList("on", "true", "yes", "да").contains(value.toLowerCase(Locale.ROOT));
                break;
            case "price":
                price = value.equals("0") ? 0 : Money.parse(value);
                if (price < 0) {
                    plugin.messages().send(s, "command.number", "text", Messages.literal(value));
                    return;
                }
                break;
            case "cooldown":
                cooldown = Times.parse(value);
                if (cooldown < 0) {
                    plugin.messages().send(s, "base.bad-time", "text", Messages.literal(value));
                    return;
                }
                break;
            default:
                throw new Commands.Usage();
        }
        all.put(w.id, new Warp(w.id, w.spot, title, about, icon, permission, price, cooldown));
        file.save();
        plugin.messages().send(s, "warp.edited", "warp", w.id);
    }

    void command(CommandSender s, String[] args) {
        if (args.length == 0) {
            if (s instanceof Player) {
                menu((Player) s, 0);
            } else {
                s.sendMessage(String.join(", ", all.keySet()));
            }
            return;
        }
        Player who = s instanceof Player ? (Player) s : null;
        if (args.length > 1 && s.hasPermission("startyfy.warp.others")) {
            who = base.online(s, args[1]);
            if (who == null) {
                return;
            }
        } else if (who == null) {
            throw new Commands.Usage();
        }
        Warp w = all.get(args[0].toLowerCase(Locale.ROOT));
        if (w == null || !may(s, w)) {
            plugin.messages().send(s, "warp.none", "warp", Messages.literal(args[0]));
            return;
        }
        Player p = who;
        if (who != s) {
            Location to = Spot.read(w.spot);
            if (to == null) {
                plugin.messages().send(s, "travel.no-world");
                return;
            }
            plugin.sched().with(p, () -> base.travels().move(p, to, () -> plugin.messages().send(p, "warp.here", "warp", w.title), () -> { }));
            plugin.messages().send(s, "warp.sent", "warp", w.title, "player", p.getName());
        } else {
            go(p, w);
        }
    }

    /** Paid only after he has arrived; the way there is checked before. */
    private void go(Player p, Warp w) {
        boolean free = p.hasPermission("startyfy.warps.free");
        long left = free ? 0 : base.cooldowns().left(p.getUniqueId(), "warp-" + w.id);
        if (left > 0) {
            plugin.messages().send(p, "base.cooldown", "time", plugin.messages().time(left));
            return;
        }
        double price = free ? 0 : w.price;
        if (price > base.money().balance(p) && price > 0) {
            plugin.messages().send(p, "money.not-enough", "sum", base.money().show(price - base.money().balance(p)));
            return;
        }
        String pause = "warp-" + w.id;
        base.travels().go(p, Spot.read(w.spot), () -> { // the money may be gone since then
            if (!base.money().take(p, price)) {
                plugin.messages().send(p, "money.not-enough", "sum", base.money().show(Math.max(0, price - base.money().balance(p))));
                return false;
            }
            if (!free && w.cooldown > 0 && !base.cooldowns().start(p.getUniqueId(), pause, w.cooldown)) {
                base.money().giveBack(p, price);
                return false;
            }
            return true;
        }, () -> {
            base.money().giveBack(p, price);
            base.cooldowns().clear(p.getUniqueId(), pause);
        }, () -> plugin.messages().send(p, price > 0 ? "warp.paid" : "warp.here", "warp", w.title, "price", base.money().show(price)));
    }

    void menu(Player p, int page) {
        List<Warp> list = new ArrayList<>();
        for (Warp w : all.values()) {
            if (may(p, w)) {
                list.add(w);
            }
        }
        if (list.isEmpty()) {
            plugin.messages().send(p, p.hasPermission("startyfy.setwarp") ? "warp.empty-admin" : "warp.empty");
            return;
        }
        Icons icons = plugin.icons();
        Pages pages = new Pages(plugin, p, "warps", list.size(), page);
        for (int i = 0; i < pages.here(); i++) {
            Warp w = list.get(pages.from() + i);
            long left = base.cooldowns().left(p.getUniqueId(), "warp-" + w.id);
            pages.menu.put(pages.slot(i), icons.text(Icons.look(w.icon, Material.ENDER_PEARL), p, "warps", "warp", "warp", w.title,
                    "about", w.about.isEmpty() ? "" : plugin.messages().raw("gui.warps.about", "{text}").replace("{text}", w.about),
                    "price", w.price > 0 ? plugin.messages().raw("gui.warps.price", "{price}").replace("{price}", base.money().show(w.price)) : "",
                    "wait", left > 0 ? plugin.messages().raw("gui.warps.wait", "{time}").replace("{time}", plugin.messages().time(left)) : ""), (pl, click) -> {
                pl.closeInventory();
                go(pl, w);
            });
        }
        pages.open(next -> menu(p, next));
    }
}
