package me.tearsmilk.bowfy.command;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.bow.BowType.Stat;
import me.tearsmilk.bowfy.economy.BuiltInEconomy;
import me.tearsmilk.bowfy.economy.Economy;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public final class BowCommand implements TabExecutor {

    private static final List<String> PLAYER = Arrays.asList("shop", "mode", "upgrade", "refill", "buy", "list", "balance", "help");
    private static final List<String> ADMIN = Arrays.asList("give", "unlock", "level", "eco", "export", "reload");

    private final BowFyPlugin plugin;

    public BowCommand(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? (sender instanceof Player ? "shop" : "help") : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !sender.hasPermission("bowfy.admin")) {
            plugin.messages().send(sender, "general.no-permission");
            return true;
        }
        switch (sub) {
            case "shop":
                shop(sender, args);
                break;
            case "mode":
                mode(sender, args);
                break;
            case "upgrade":
                upgrade(sender, args);
                break;
            case "refill":
                self(sender, p -> plugin.purchases().refill(p));
                break;
            case "buy":
                buy(sender, args);
                break;
            case "list":
                list(sender);
                break;
            case "balance":
                self(sender, p -> {
                    Economy e = plugin.economy().resolve(null);
                    plugin.messages().send(p, e == null ? "shop.no-economy" : "eco.balance", "player", p.getName(),
                            "balance", e == null ? "" : plugin.purchases().money(e, e.balance(p)));
                });
                break;
            case "give":
                give(sender, args);
                break;
            case "unlock":
                unlock(sender, args);
                break;
            case "level":
                level(sender, args);
                break;
            case "eco":
                eco(sender, args);
                break;
            case "export":
                export(sender, args);
                break;
            case "reload":
                plugin.reloadAll();
                plugin.messages().send(sender, "general.reloaded", "bows", String.valueOf(plugin.bows().all().size()),
                        "modes", String.valueOf(plugin.modes().all().size()));
                break;
            default:
                plugin.messages().sendList(sender, "help.player");
                if (sender.hasPermission("bowfy.admin")) {
                    plugin.messages().sendList(sender, "help.admin");
                }
        }
        return true;
    }

    private interface Task {
        void run(Player player);
    }

    private void self(CommandSender sender, Task task) {
        if (sender instanceof Player) {
            plugin.sched().entity((Player) sender, () -> task.run((Player) sender));
        } else {
            plugin.messages().send(sender, "general.player-only");
        }
    }

    private void shop(CommandSender sender, String[] args) {
        if (!plugin.getConfig().getBoolean("shop.enabled", true)) {
            plugin.messages().send(sender, "shop.disabled");
            return;
        }
        if (!sender.hasPermission("bowfy.shop")) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        if (args.length > 1 && sender.hasPermission("bowfy.admin")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.messages().send(sender, "general.no-player");
            } else {
                plugin.sched().entity(target, () -> plugin.menus().shop(target, false, 0));
            }
            return;
        }
        self(sender, p -> plugin.menus().shop(p, false, 0));
    }

    private void mode(CommandSender sender, String[] args) {
        self(sender, p -> {
            EquipmentSlot hand = plugin.bowHand(p);
            if (hand == null) {
                plugin.messages().send(p, "shop.hold-bow");
            } else if (args.length < 2) {
                plugin.menus().wheel(p, 0);
            } else {
                Mode m = plugin.modes().get(args[1]);
                if (m == null) {
                    plugin.messages().send(p, "general.no-mode");
                } else if (!plugin.bowListener().select(p, hand, m)) {
                    plugin.messages().send(p, "use.locked", "mode", m.name);
                }
            }
        });
    }

    private void upgrade(CommandSender sender, String[] args) {
        Stat stat = args.length > 1 ? stat(args[1]) : null;
        if (args.length > 1 && stat == null) {
            plugin.messages().send(sender, "general.no-stat");
            return;
        }
        self(sender, p -> {
            if (stat == null) {
                plugin.menus().upgrades(p);
            } else {
                plugin.purchases().upgrade(p, stat);
            }
        });
    }

    /** /bow buy bow|mode id [player]; the player is for menus that run console commands. */
    private void buy(CommandSender sender, String[] args) {
        boolean bow = args.length > 1 && args[1].equalsIgnoreCase("bow");
        BowType type = bow && args.length > 2 ? plugin.bows().get(args[2]) : null;
        Mode mode = !bow && args.length > 2 && args[1].equalsIgnoreCase("mode") ? plugin.modes().get(args[2]) : null;
        if (type == null && mode == null) {
            plugin.messages().send(sender, args.length < 3 ? "shop.usage" : bow ? "general.no-bow" : "general.no-mode");
            return;
        }
        Player buyer = sender instanceof Player ? (Player) sender : null;
        if (args.length > 3 && sender.hasPermission("bowfy.admin")) {
            buyer = Bukkit.getPlayerExact(args[3]);
        }
        if (buyer == null) {
            plugin.messages().send(sender, args.length > 3 ? "general.no-player" : "general.player-only");
            return;
        }
        Player player = buyer;
        plugin.sched().entity(player, () -> {
            if (type != null) {
                plugin.purchases().bow(player, type);
            } else {
                plugin.purchases().mode(player, mode);
            }
        });
    }

    private void list(CommandSender sender) {
        plugin.messages().send(sender, "list.bows");
        for (BowType t : plugin.bows().all()) {
            sender.sendMessage(plugin.messages().get("list.line", "id", t.id, "name", t.name, "rarity", t.rarity.name,
                    "price", t.sold ? plugin.purchases().price(t.price, t.currency) : "-"));
        }
        plugin.messages().send(sender, "list.modes");
        for (Mode m : plugin.modes().all()) {
            sender.sendMessage(plugin.messages().get("list.line", "id", m.id, "name", m.name, "rarity", m.rarity.name,
                    "price", m.sold ? plugin.purchases().price(m.price, m.currency) : "-"));
        }
    }

    private void give(CommandSender sender, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        BowType type = args.length > 2 ? plugin.bows().get(args[2]) : null;
        Mode mode = args.length > 3 ? plugin.modes().get(args[3]) : null;
        if (target == null || type == null || args.length > 3 && mode == null) {
            plugin.messages().send(sender, target == null ? "general.no-player" : type == null ? "general.no-bow" : "general.no-mode");
            return;
        }
        if (mode != null && !type.allows(mode.id)) {
            plugin.messages().send(sender, "shop.not-allowed", "mode", mode.name, "bow", type.name);
            return;
        }
        plugin.sched().entity(target, () -> {
            for (ItemStack rest : target.getInventory().addItem(plugin.items().create(type, mode)).values()) {
                target.getWorld().dropItem(target.getLocation(), rest);
            }
        });
        plugin.messages().send(sender, "give.done", "player", target.getName(), "bow", type.name);
    }

    /** /bow unlock player mode|all: adds modes to the bow in the player's hand. */
    private void unlock(CommandSender sender, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        boolean all = args.length > 2 && args[2].equalsIgnoreCase("all");
        Mode mode = args.length > 2 ? plugin.modes().get(args[2]) : null;
        if (target == null || mode == null && !all) {
            plugin.messages().send(sender, target == null ? "general.no-player" : "general.no-mode");
            return;
        }
        change(sender, target, bow -> {
            int before = bow.modes.size();
            for (Mode m : plugin.modes().all()) {
                if ((all || m.equals(mode)) && bow.type.allows(m.id)) {
                    bow.modes.add(m.id);
                }
            }
            return bow.modes.size() > before;
        });
    }

    /** /bow level player damage|speed|cooldown n */
    private void level(CommandSender sender, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        Stat stat = args.length > 2 ? stat(args[2]) : null;
        int level = -1;
        try {
            level = args.length > 3 ? Integer.parseInt(args[3]) : -1;
        } catch (NumberFormatException ignored) {
            // reported below
        }
        if (target == null || stat == null || level < 0) {
            plugin.messages().send(sender, target == null ? "general.no-player" : "general.no-stat");
            return;
        }
        int value = level;
        change(sender, target, bow -> {
            if (value > bow.type.upgrades.get(stat).max) {
                return false;
            }
            bow.level(stat, value);
            return true;
        });
    }

    private interface Edit {
        boolean apply(BowState bow);
    }

    private void change(CommandSender sender, Player target, Edit edit) {
        plugin.sched().entity(target, () -> {
            EquipmentSlot hand = plugin.bowHand(target);
            ItemStack item = hand == null ? null : plugin.held(target, hand);
            BowState bow = plugin.items().read(item);
            boolean ok = bow != null && edit.apply(bow);
            if (ok) {
                plugin.hold(target, hand, plugin.items().write(item, bow));
            }
            plugin.messages().send(sender, ok ? "give.changed" : bow == null ? "give.no-bow" : "give.nothing",
                    "player", target.getName(), "bow", bow == null ? "" : bow.type.name);
        });
    }

    private void eco(CommandSender sender, String[] args) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
        if (target == null) {
            plugin.messages().send(sender, args.length > 2 ? "general.no-player" : "eco.usage");
            return;
        }
        if (eco.closed(target) && !(args[1].equalsIgnoreCase("set") && eco.available())) {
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
        switch (args[1].toLowerCase(Locale.ROOT)) {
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
                ok = false;
        }
        plugin.messages().send(sender, ok ? "eco.balance" : "eco.usage", "player", target.getName(),
                "balance", plugin.purchases().money(eco, eco.balance(target)));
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
            plugin.getLogger().log(Level.WARNING, "Could not write the files", e);
            plugin.messages().send(sender, "general.error");
        }
    }

    private static Stat stat(String name) {
        try {
            return Stat.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("bowfy.admin");
        String sub = args[0].toLowerCase(Locale.ROOT);
        List<String> options = new ArrayList<>();
        switch (args.length) {
            case 1:
                options.addAll(PLAYER);
                if (admin) {
                    options.addAll(ADMIN);
                }
                break;
            case 2:
                if (admin && Arrays.asList("give", "unlock", "level", "shop").contains(sub)) {
                    return null; // online players
                }
                if (sub.equals("mode")) {
                    usable(sender, options);
                } else if (sub.equals("upgrade")) {
                    stats(options);
                } else if (sub.equals("buy")) {
                    options.addAll(Arrays.asList("bow", "mode"));
                } else if (admin && sub.equals("eco")) {
                    options.addAll(Arrays.asList("give", "take", "set", "balance"));
                } else if (admin && sub.equals("export")) {
                    options.addAll(Arrays.asList("deluxemenus", "chestcommands"));
                }
                break;
            case 3:
                if (sub.equals("buy") && args[1].equalsIgnoreCase("bow") || admin && sub.equals("give")) {
                    for (BowType t : plugin.bows().all()) {
                        options.add(t.id);
                    }
                } else if (sub.equals("buy") && args[1].equalsIgnoreCase("mode") || admin && sub.equals("unlock")) {
                    modes(options);
                    if (sub.equals("unlock")) {
                        options.add("all");
                    }
                } else if (admin && sub.equals("level")) {
                    stats(options);
                } else if (admin && sub.equals("eco")) {
                    return null;
                }
                break;
            case 4:
                if (admin && sub.equals("give")) {
                    modes(options);
                } else if (admin && sub.equals("buy")) {
                    return null;
                }
                break;
            default:
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.startsWith(typed));
        return options;
    }

    private void modes(List<String> out) {
        for (Mode m : plugin.modes().all()) {
            out.add(m.id);
        }
    }

    private void usable(CommandSender sender, List<String> out) {
        if (sender instanceof Player) {
            Player p = (Player) sender;
            EquipmentSlot hand = plugin.bowHand(p);
            if (hand != null) {
                for (Mode m : plugin.items().usable(p, plugin.items().read(plugin.held(p, hand)))) {
                    out.add(m.id);
                }
            }
        }
    }

    private static void stats(List<String> out) {
        for (Stat s : Stat.values()) {
            out.add(s.name().toLowerCase(Locale.ROOT));
        }
    }
}
