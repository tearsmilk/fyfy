package me.tearsmilk.totemsfy.command;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.economy.BuiltInEconomy;
import me.tearsmilk.totemsfy.totem.Totem;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public final class TotemsCommand implements TabExecutor {

    private static final List<String> ADMIN = Arrays.asList("give", "eco", "pack", "export", "reload");

    private final TotemsFyPlugin plugin;

    public TotemsCommand(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? (sender instanceof Player ? "shop" : "help") : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !sender.hasPermission("totemsfy.admin")) {
            plugin.messages().send(sender, "general.no-permission");
            return true;
        }
        switch (sub) {
            case "shop":
                shop(sender, args);
                break;
            case "buy":
                buy(sender, args);
                break;
            case "list":
                for (Totem t : plugin.totems().all()) {
                    sender.sendMessage(plugin.messages().get("list.line", "id", t.id, "totem", plugin.items().displayName(t),
                            "price", plugin.purchases().price(t), "charges", String.valueOf(t.charges)));
                }
                break;
            case "balance":
                if (sender instanceof Player) {
                    me.tearsmilk.totemsfy.economy.Economy e = plugin.economy().resolve(null);
                    plugin.messages().send(sender, e == null ? "shop.no-economy" : "eco.balance",
                            "player", sender.getName(), "balance", e == null ? "" : plugin.purchases().money(e, e.balance((Player) sender)));
                } else {
                    plugin.messages().send(sender, "general.player-only");
                }
                break;
            case "give":
                give(sender, args);
                break;
            case "eco":
                eco(sender, args);
                break;
            case "pack":
                pack(sender, args);
                break;
            case "export":
                export(sender, args);
                break;
            case "reload":
                plugin.reloadAll();
                plugin.messages().send(sender, "general.reloaded", "count", String.valueOf(plugin.totems().all().size()));
                break;
            default:
                plugin.messages().sendList(sender, sender.hasPermission("totemsfy.admin") ? "help.admin" : "help.player");
        }
        return true;
    }

    private void shop(CommandSender sender, String[] args) {
        Player target = args.length > 1 && sender.hasPermission("totemsfy.admin") ? Bukkit.getPlayerExact(args[1])
                : sender instanceof Player ? (Player) sender : null;
        if (target == null) {
            plugin.messages().send(sender, args.length > 1 ? "general.no-player" : "general.player-only");
        } else if (!plugin.getConfig().getBoolean("shop.enabled", true)) {
            plugin.messages().send(sender, "shop.disabled");
        } else if (!sender.hasPermission("totemsfy.shop")) {
            plugin.messages().send(sender, "general.no-permission");
        } else {
            plugin.sched().entity(target, () -> plugin.shop().open(target, 0));
        }
    }

    /** /totems buy id [amount], and for menus run from the console: /totems buy id amount player */
    private void buy(CommandSender sender, String[] args) {
        Totem totem = args.length > 1 ? plugin.totems().get(args[1]) : null;
        if (totem == null) {
            plugin.messages().send(sender, "general.no-totem");
            return;
        }
        int amount = args.length > 2 ? number(args[2]) : 1;
        Player buyer = sender instanceof Player ? (Player) sender : null;
        if (args.length > 3 && sender.hasPermission("totemsfy.admin")) {
            buyer = Bukkit.getPlayerExact(args[3]);
        }
        if (buyer == null) {
            plugin.messages().send(sender, args.length > 3 ? "general.no-player" : "general.player-only");
            return;
        }
        Player player = buyer;
        plugin.sched().entity(player, () -> plugin.purchases().buy(player, totem, amount));
    }

    private void give(CommandSender sender, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        if (target == null) {
            plugin.messages().send(sender, "general.no-player");
            return;
        }
        boolean all = args.length > 2 && args[2].equalsIgnoreCase("all");
        Totem totem = args.length > 2 ? plugin.totems().get(args[2]) : null;
        if (totem == null && !all) {
            plugin.messages().send(sender, "general.no-totem");
            return;
        }
        int amount = args.length > 3 ? number(args[3]) : 1;
        if (amount < 1 || amount > 36) {
            plugin.messages().send(sender, "shop.bad-amount", "max", "36");
            return;
        }
        plugin.sched().entity(target, () -> {
            for (Totem t : all ? plugin.totems().all() : Collections.singleton(totem)) {
                for (int i = 0; i < amount; i++) {
                    for (ItemStack rest : target.getInventory().addItem(plugin.items().create(t)).values()) {
                        target.getWorld().dropItem(target.getLocation(), rest);
                    }
                }
            }
        });
        plugin.messages().send(sender, "give.done", "player", target.getName(), "amount", String.valueOf(amount),
                "totem", all ? "all" : plugin.items().displayName(totem));
    }

    private void eco(CommandSender sender, String[] args) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (target == null) {
            plugin.messages().send(sender, args.length > 2 ? "general.no-player" : "eco.usage");
            return;
        }
        if (Arrays.asList("give", "take", "set", "balance").contains(action) && eco.closed(target) && !(action.equals("set") && eco.available())) {
            plugin.messages().send(sender, "eco.closed", "player", target.getName());
            return;
        }
        double amount = -1;
        try {
            amount = args.length > 3 ? Double.parseDouble(args[3]) : -1;
        } catch (NumberFormatException ignored) {
            // reported below
        }
        boolean ok;
        switch (action) {
            case "give":
                ok = eco.deposit(target, amount);
                break;
            case "take":
                ok = eco.withdraw(target, amount);
                break;
            case "set":
                ok = eco.set(target, amount);
                break;
            case "balance":
                ok = true;
                break;
            default:
                plugin.messages().send(sender, "eco.usage");
                return;
        }
        plugin.messages().send(sender, ok ? "eco.balance" : args.length > 3 ? "eco.refused" : "eco.usage", "player", target.getName(),
                "balance", plugin.purchases().money(eco, eco.balance(target)));
    }

    private void pack(CommandSender sender, String[] args) {
        try {
            if (args.length > 1 && args[1].equalsIgnoreCase("install")) {
                List<String> places = plugin.packs().install();
                plugin.messages().send(sender, places.isEmpty() ? "pack.nowhere" : "pack.installed", "places", String.join(", ", places));
            } else {
                plugin.messages().send(sender, "pack.zip", "file", plugin.packs().zip().getPath());
            }
        } catch (IOException e) {
            failed(sender, e);
        }
    }

    private void export(CommandSender sender, String[] args) {
        String to = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!to.equals("deluxemenus") && !to.equals("chestcommands")) {
            plugin.messages().send(sender, "export.usage");
            return;
        }
        try {
            plugin.messages().send(sender, "export.done", "file", plugin.exporter().export(to.equals("deluxemenus")).getPath());
        } catch (IOException e) {
            failed(sender, e);
        }
    }

    private void failed(CommandSender sender, IOException e) {
        plugin.getLogger().log(Level.WARNING, "Could not write the files", e);
        plugin.messages().send(sender, "general.error");
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("totemsfy.admin");
        List<String> options = new ArrayList<>();
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            options.addAll(Arrays.asList("shop", "buy", "list", "balance", "help"));
            if (admin) {
                options.addAll(ADMIN);
            }
        } else if (args.length == 2 && sub.equals("buy") || args.length == 3 && sub.equals("give") && admin) {
            for (Totem t : plugin.totems().all()) {
                options.add(t.id);
            }
        } else if (admin && args.length == 2) {
            switch (sub) {
                case "give":
                    return null; // online players
                case "eco":
                    options.addAll(Arrays.asList("give", "take", "set", "balance"));
                    break;
                case "pack":
                    options.add("install");
                    break;
                case "export":
                    options.addAll(Arrays.asList("deluxemenus", "chestcommands"));
                    break;
                default:
            }
        } else if (admin && args.length == 3 && sub.equals("eco")) {
            return null;
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.startsWith(typed));
        return options;
    }
}
