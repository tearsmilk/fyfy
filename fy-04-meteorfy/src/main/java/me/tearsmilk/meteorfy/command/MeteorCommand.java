package me.tearsmilk.meteorfy.command;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.BuiltInEconomy;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.meteor.Drops;
import me.tearsmilk.meteorfy.meteor.Meteor;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.meteor.Order;
import me.tearsmilk.meteorfy.meteor.Queue;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class MeteorCommand implements TabExecutor {

    private static final List<String> ADMIN = Arrays.asList("start", "stop", "drops", "point", "eco", "export", "reload");
    private static final List<String> QUEUE_ADMIN = Arrays.asList("add", "remove", "clear");

    private final MeteorFyPlugin plugin;

    public MeteorCommand(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? (sender instanceof Player ? "shop" : "help") : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !admin(sender)) {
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
            case "info":
                info(sender);
                break;
            case "list":
                for (MeteorType t : plugin.types().all()) {
                    sender.sendMessage(plugin.messages().line(sender, "list.line", "id", t.id, "type", t.name,
                            "rarity", plugin.messages().raw("rarity." + t.rarity.key(), t.rarity.key()),
                            "price", t.sold ? plugin.purchases().price(t) : "-"));
                }
                break;
            case "balance":
                if (sender instanceof Player) {
                    Economy e = plugin.economy().resolve(null);
                    plugin.messages().send(sender, e == null ? "shop.no-economy" : "eco.balance",
                            "player", sender.getName(), "balance", e == null ? "" : plugin.purchases().money(e, e.balance((Player) sender)));
                } else {
                    plugin.messages().send(sender, "general.player-only");
                }
                break;
            case "guide":
                if (sender instanceof Player) {
                    Player p = (Player) sender;
                    plugin.sched().entity(p, () -> plugin.messages().send(p, plugin.guide().toggle(p) ? "general.guide-on" : "general.guide-off"));
                } else {
                    plugin.messages().send(sender, "general.player-only");
                }
                break;
            case "queue":
                queue(sender, args);
                break;
            case "start":
                start(sender, args);
                break;
            case "stop":
                plugin.sched().global(() -> plugin.messages().send(sender, plugin.meteors().stop() ? "admin.stopped" : "admin.nothing"));
                break;
            case "drops":
                drops(sender, args);
                break;
            case "point":
                point(sender, args);
                break;
            case "eco":
                eco(sender, args);
                break;
            case "export":
                export(sender, args);
                break;
            case "reload":
                plugin.reloadAll();
                plugin.messages().send(sender, "general.reloaded", "count", String.valueOf(plugin.types().all().size()));
                break;
            default:
                plugin.messages().sendList(sender, admin(sender) ? "help.admin" : "help.player");
                if (admin(sender) && plugin.messages().rawList("help.admin").stream().noneMatch(l -> l.contains("/meteor drops"))) {
                    sender.sendMessage(plugin.messages().line(sender, "drops.help")); // a texts file from an older version
                }
        }
        return true;
    }

    private static boolean admin(CommandSender sender) {
        return sender.hasPermission("meteorfy.admin");
    }

    /** /meteor drops [type|all] */
    private void drops(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.player-only");
            return;
        }
        String type = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null;
        if (type != null && !type.equals(Drops.ALL) && plugin.types().get(type) == null) {
            plugin.messages().send(sender, "general.no-type");
            return;
        }
        Player p = (Player) sender;
        plugin.sched().entity(p, () -> plugin.dropsGui().open(p, type, 0));
    }

    private void shop(CommandSender sender, String[] args) {
        Player target = args.length > 1 && admin(sender) ? Bukkit.getPlayerExact(args[1])
                : sender instanceof Player ? (Player) sender : null;
        if (target == null) {
            plugin.messages().send(sender, args.length > 1 ? "general.no-player" : "general.player-only");
        } else if (!plugin.getConfig().getBoolean("shop.enabled", true)) {
            plugin.messages().send(sender, "shop.disabled");
        } else if (!sender.hasPermission("meteorfy.shop")) {
            plugin.messages().send(sender, "general.no-permission");
        } else {
            plugin.sched().entity(target, () -> plugin.shop().open(target, 0));
        }
    }

    /** /meteor buy id, and for menus run from the console: /meteor buy id player */
    private void buy(CommandSender sender, String[] args) {
        MeteorType type = args.length > 1 ? plugin.types().get(args[1]) : null;
        if (type == null) {
            plugin.messages().send(sender, "general.no-type");
            return;
        }
        Player buyer = args.length > 2 && admin(sender) ? Bukkit.getPlayerExact(args[2])
                : sender instanceof Player ? (Player) sender : null;
        if (buyer == null) {
            plugin.messages().send(sender, args.length > 2 ? "general.no-player" : "general.player-only");
            return;
        }
        plugin.sched().entity(buyer, () -> plugin.purchases().buy(buyer, type));
    }

    private void info(CommandSender sender) {
        Meteor m = plugin.meteors().current();
        if (m != null && m.site != null) {
            boolean landed = m.state() == Meteor.State.LANDED;
            for (String line : plugin.messages().rawList(landed ? "info.landed" : "info.coming")) {
                sender.sendMessage(Messages.format(sender instanceof Player ? (Player) sender : null, line, plugin.meteors().values(m)));
            }
            return;
        }
        if (plugin.meteors().waitsForPlayers()) {
            plugin.messages().send(sender, "info.waiting", "min", String.valueOf(plugin.getConfig().getInt("schedule.min-players", 2)));
            return;
        }
        long next = plugin.meteors().nextIn();
        plugin.messages().send(sender, next < 0 ? "info.no-schedule" : "info.next", "time", plugin.meteors().time(next));
    }

    private void queue(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!QUEUE_ADMIN.contains(action)) {
            List<Order> orders = plugin.queue().list();
            if (orders.isEmpty()) {
                plugin.messages().send(sender, "queue.empty");
            }
            for (int i = 0; i < orders.size(); i++) {
                Order o = orders.get(i);
                MeteorType t = plugin.types().get(o.type);
                sender.sendMessage(plugin.messages().line(sender, "queue.line", "n", String.valueOf(i + 1),
                        "type", t == null ? o.type : t.name, "player", o.name.isEmpty() ? "-" : o.name));
            }
            return;
        }
        if (!admin(sender)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        switch (action) {
            case "add": { // /meteor queue add <type|random> [name shown in the announcement]
                MeteorType type = args.length > 2 ? type(args[2]) : null;
                if (type == null) {
                    plugin.messages().send(sender, "general.no-type");
                    return;
                }
                Queue.Result r = plugin.queue().add(Queue.order(type.id, null, args.length > 3 ? args[3] : "", 0, "builtin"),
                        false, () -> true, () -> { });
                plugin.messages().send(sender, r == Queue.Result.ADDED ? "queue.added" : "general.error", "type", type.name,
                        "place", String.valueOf(plugin.queue().list().size()));
                break;
            }
            case "remove": {
                List<Order> orders = plugin.queue().list();
                int n = args.length > 2 ? number(args[2]) : -1;
                if (n < 1 || n > orders.size()) {
                    plugin.messages().send(sender, "queue.bad-number");
                    return;
                }
                remove(sender, Collections.singletonList(orders.get(n - 1)));
                break;
            }
            default:
                remove(sender, plugin.queue().list());
        }
    }

    /** An order that is already in the air is not touched: /meteor stop is for that. */
    private void remove(CommandSender sender, List<Order> orders) {
        plugin.sched().global(() -> {
            Meteor m = plugin.meteors().current();
            int count = 0;
            for (Order o : orders) {
                if ((m == null || m.order == null || !m.order.id.equals(o.id)) && plugin.queue().cancel(o)) {
                    count++;
                }
            }
            plugin.messages().send(sender, "queue.removed", "count", String.valueOf(count));
        });
    }

    private MeteorType type(String id) {
        return id.equalsIgnoreCase("random") ? plugin.types().random(ThreadLocalRandom.current()) : plugin.types().get(id);
    }

    /** /meteor start [type|random] [here | x z [world]] */
    private void start(CommandSender sender, String[] args) {
        MeteorType type = type(args.length > 1 ? args[1] : "random");
        if (type == null) {
            plugin.messages().send(sender, "general.no-type");
            return;
        }
        Location at = null;
        if (args.length > 2) {
            if (args[2].equalsIgnoreCase("here") && sender instanceof Player) {
                at = ((Player) sender).getLocation();
                Integer y = plugin.terrain().floor(at);
                at.setY(y == null ? Double.NaN : y);
            } else if (args.length > 3) {
                World world = args.length > 4 ? Bukkit.getWorld(args[4]) : sender instanceof Player ? ((Player) sender).getWorld() : Bukkit.getWorlds().get(0);
                try {
                    at = world == null ? null : new Location(world, Integer.parseInt(args[2]), Double.NaN, Integer.parseInt(args[3]));
                } catch (NumberFormatException ignored) {
                    // reported below
                }
            }
            if (at == null) {
                plugin.messages().send(sender, "admin.start-usage");
                return;
            }
        }
        Location place = at;
        plugin.sched().global(() -> plugin.messages().send(sender,
                plugin.meteors().begin(type, null, place, sender) ? "admin.started" : "admin.busy", "type", type.name));
    }

    private void point(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if (action.equals("add")) {
            if (!(sender instanceof Player)) {
                plugin.messages().send(sender, "general.player-only");
                return;
            }
            Player p = (Player) sender;
            plugin.sched().entity(p, () -> {
                Integer y = plugin.terrain().floor(p.getLocation());
                if (y == null) {
                    plugin.messages().send(p, "admin.no-place");
                    return;
                }
                Location ground = p.getLocation();
                ground.setY(y);
                plugin.points().add(ground);
                plugin.messages().send(p, "admin.point-added");
            });
        } else if (action.equals("remove")) {
            plugin.messages().send(sender, plugin.points().remove((args.length > 2 ? number(args[2]) : 0) - 1) ? "admin.point-removed" : "queue.bad-number");
        } else {
            List<String> points = plugin.points().list();
            if (points.isEmpty()) {
                plugin.messages().send(sender, "admin.no-points");
            }
            for (int i = 0; i < points.size(); i++) {
                sender.sendMessage(plugin.messages().get("admin.point-line", "n", String.valueOf(i + 1), "point", points.get(i)));
            }
        }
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

    private void export(CommandSender sender, String[] args) {
        String to = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!to.equals("deluxemenus") && !to.equals("chestcommands")) {
            plugin.messages().send(sender, "export.usage");
            return;
        }
        try {
            plugin.messages().send(sender, "export.done", "file", plugin.exporter().export(to.equals("deluxemenus")).getPath());
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write the file", e);
            plugin.messages().send(sender, "general.error");
        }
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
        boolean admin = admin(sender);
        List<String> options = new ArrayList<>();
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            options.addAll(Arrays.asList("shop", "buy", "info", "list", "queue", "guide", "balance", "help"));
            if (admin) {
                options.addAll(ADMIN);
            }
        } else if (args.length == 2) {
            switch (sub) {
                case "buy":
                    for (MeteorType t : plugin.types().all()) {
                        if (t.sold) {
                            options.add(t.id);
                        }
                    }
                    break;
                case "start":
                    types(options, admin);
                    break;
                case "drops":
                    if (admin) {
                        options.add(Drops.ALL);
                        plugin.types().all().forEach(t -> options.add(t.id));
                    }
                    break;
                case "queue":
                    options.addAll(admin ? QUEUE_ADMIN : Collections.emptyList());
                    break;
                case "point":
                    options.addAll(admin ? Arrays.asList("add", "remove", "list") : Collections.emptyList());
                    break;
                case "eco":
                    options.addAll(admin ? Arrays.asList("give", "take", "set", "balance") : Collections.emptyList());
                    break;
                case "export":
                    options.addAll(admin ? Arrays.asList("deluxemenus", "chestcommands") : Collections.emptyList());
                    break;
                case "shop":
                    return admin ? null : options; // online players
                default:
            }
        } else if (args.length == 3 && admin) {
            if (sub.equals("queue") && args[1].equalsIgnoreCase("add")) {
                types(options, true);
            } else if (sub.equals("start")) {
                options.add("here");
            } else if (sub.equals("eco") || sub.equals("buy")) {
                return null;
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.startsWith(typed));
        return options;
    }

    private void types(List<String> options, boolean admin) {
        if (admin) {
            options.add("random");
            for (MeteorType t : plugin.types().all()) {
                options.add(t.id);
            }
        }
    }
}
