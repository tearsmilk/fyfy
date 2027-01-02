package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.money.OwnBank;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /systematic, for admins. */
public final class SystematicCommand implements TabExecutor {

    private final SystematicPlugin plugin;

    public SystematicCommand(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String path, String... values) {
        plugin.messages().send(s, path, values);
    }

    /** Somebody who has been here; null = he was told. */
    private OfflinePlayer who(CommandSender s, String name) {
        Player here = Bukkit.getPlayerExact(name);
        OfflinePlayer p = here != null ? here : Bukkit.getOfflinePlayerIfCached(name);
        if (p == null) {
            say(s, "general.no-player", "player", name);
        }
        return p;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (what.equals("reload") && a.length == 1) {
            boolean fine = plugin.reloadAll();
            say(s, fine ? "general.reloaded" : "general.reloaded-errors");
            if (!fine) {
                plugin.errors().forEach(e -> say(s, "general.reloaded-error", "error", e));
            }
        } else if (what.equals("pebbles") && a.length > 2) {
            pebbles(s, a);
        } else if (what.equals("money") && a.length == 3) {
            money(s, a);
        } else if (what.equals("item") || what.equals("items")) {
            item(s, a);
        } else {
            plugin.messages().sendList(s, "general.help");
        }
        return true;
    }

    private void pebbles(CommandSender s, String[] a) {
        String what = a[1].toLowerCase(Locale.ROOT);
        int n = a.length > 3 && a[3].matches("\\d{1,5}") ? Integer.parseInt(a[3]) : 0;
        if (!what.equals("count") && (n == 0 || !what.equals("give") && !what.equals("take"))) {
            plugin.messages().sendList(s, "general.help");
            return;
        }
        OfflinePlayer to = who(s, a[2]);
        if (to == null) {
            return;
        }
        String name = to.getName() == null ? a[2] : to.getName();
        Player p = to.getPlayer();
        String count = String.valueOf(n);
        if (what.equals("give")) {
            if (p != null && plugin.pebbles().give(p, n, "/systematic by " + s.getName())) {
                say(s, "pebble.given", "player", name, "count", count);
            } else if (plugin.pebbles().send(to.getUniqueId(), name, n, "/systematic by " + s.getName())) {
                say(s, "pebble.sent", "player", name, "count", count);
            } else {
                say(s, "pebble.off");
            }
            return;
        }
        if (p == null) {
            say(s, "general.not-here", "player", name);
        } else if (what.equals("count")) {
            say(s, "pebble.count", "player", name, "count", String.valueOf(plugin.pebbles().count(p)));
        } else {
            say(s, plugin.pebbles().take(p, n, "/systematic by " + s.getName()) ? "pebble.taken" : "pebble.not-so-many", "player", name, "count", count);
        }
    }

    /** /systematic item give NAME ID [AMOUNT] | list: the combat items. */
    private void item(CommandSender s, String[] a) {
        me.tearsmilk.systematic.combat.CombatItems items = plugin.combat();
        me.tearsmilk.systematic.util.Messages m = items.messages();
        String ids = String.join(", ", items.all().stream().map(me.tearsmilk.systematic.combat.CombatItem::id).toList());
        if (a.length >= 4 && a.length <= 5 && a[1].equalsIgnoreCase("give")) {
            Player p = Bukkit.getPlayerExact(a[2]);
            me.tearsmilk.systematic.combat.CombatItem item = items.get(a[3]);
            int n = a.length == 5 ? (a[4].matches("\\d{1,4}") ? Integer.parseInt(a[4]) : 0) : 1;
            if (p == null) {
                m.send(s, "command.no-player", "player", a[2]);
            } else if (item == null) {
                m.send(s, "command.no-item", "item", a[3], "items", ids);
            } else if (n < 1 || n > 2304) {
                m.send(s, "command.bad-amount", "amount", a[4]);
            } else {
                for (int left = n; left > 0; left -= 64) {
                    for (org.bukkit.inventory.ItemStack rest : p.getInventory().addItem(items.create(item, Math.min(64, left))).values()) {
                        p.getWorld().dropItem(p.getLocation(), rest, i -> i.setOwner(p.getUniqueId()));
                    }
                }
                m.send(s, "command.given", "amount", String.valueOf(n), "item", item.id(), "player", p.getName());
            }
            return;
        }
        m.sendList(s, "command.usage", "items", ids);
    }

    /** Only for the money of this plugin itself. */
    private void money(CommandSender s, String[] a) {
        if (!(plugin.bank("") instanceof OwnBank own)) {
            say(s, "general.other-money");
            return;
        }
        OfflinePlayer to = a[2].matches("\\d{1,12}") ? who(s, a[1]) : null;
        if (to != null && own.set(to.getUniqueId(), Double.parseDouble(a[2]))) {
            say(s, "general.money", "player", a[1], "price", plugin.money(own.balance(to.getUniqueId())));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        Stream<String> words = switch (a.length) {
            case 1 -> Stream.of("pebbles", "money", "item", "reload");
            case 2 -> a[0].equalsIgnoreCase("pebbles") ? Stream.of("give", "take", "count") : a[0].equalsIgnoreCase("money") ? names()
                    : a[0].equalsIgnoreCase("item") ? Stream.of("give") : Stream.empty();
            case 3 -> a[0].equalsIgnoreCase("pebbles") || a[0].equalsIgnoreCase("item") ? names() : Stream.empty();
            case 4 -> a[0].equalsIgnoreCase("item") ? plugin.combat().all().stream().map(me.tearsmilk.systematic.combat.CombatItem::id) : Stream.empty();
            default -> Stream.empty();
        };
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return words.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    private static Stream<String> names() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName);
    }
}
