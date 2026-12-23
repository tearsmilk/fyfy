package me.tearsmilk.minesfy.command;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.BuiltInEconomy;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.listener.WandListener;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.mine.MineType;
import me.tearsmilk.minesfy.mine.Rarity;
import me.tearsmilk.minesfy.shop.MenuExporter;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MinesCommand implements TabExecutor {

    private static final List<String> PLAYER = Arrays.asList("list", "tp", "info", "shop", "buy", "buyreset", "buyer", "sell", "balance", "help");
    private static final List<String> ADMIN = Arrays.asList("wand", "create", "rename", "redefine", "edit", "delete", "reset", "resetall", "queue", "addtype",
            "type", "eco", "export", "reload");

    private final MinesFyPlugin plugin;

    public MinesCommand(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String path, String... values) {
        plugin.messages().send(to, path, values);
    }

    private static String arg(String[] args, int i) {
        return args.length > i ? args[i].toLowerCase(Locale.ROOT) : null;
    }

    private Mine mine(CommandSender sender, String id) {
        Mine m = plugin.store().mine(id);
        if (m == null) {
            say(sender, "general.no-mine");
        }
        return m;
    }

    private MineType type(CommandSender sender, String id) {
        MineType t = plugin.store().type(id);
        if (t == null) {
            say(sender, "general.no-type");
        }
        return t;
    }

    /** The mine named in the command, otherwise the one the player stands at. */
    private Mine here(Player p, String id) {
        if (id != null) {
            return mine(p, id);
        }
        Mine m = plugin.store().nearest(p.getLocation(), 32);
        if (m == null && plugin.store().mines().size() == 1) {
            m = plugin.store().mines().iterator().next();
        }
        return m;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? sender instanceof Player ? "list" : "help" : arg(args, 0);
        Player player = sender instanceof Player ? (Player) sender : null;
        if (ADMIN.contains(sub) && !sender.hasPermission("minesfy.admin")) {
            say(sender, "general.no-permission");
            return true;
        }
        if (player == null && Arrays.asList("list", "tp", "shop", "buyer", "sell", "balance", "wand", "create", "redefine", "edit").contains(sub)) {
            if (sub.equals("list")) {
                for (Mine m : plugin.store().mines()) {
                    say(sender, "info.line", plugin.info().values(m));
                }
            } else {
                say(sender, "general.player-only");
            }
            return true;
        }
        switch (sub) {
            case "list":
                plugin.menus().mines(player, 0);
                break;
            case "tp": {
                Mine m = mine(sender, arg(args, 1));
                if (m != null) {
                    plugin.teleport(player, m);
                }
                break;
            }
            case "info": {
                Mine m = player != null ? here(player, arg(args, 1)) : mine(sender, arg(args, 1));
                if (m != null) {
                    say(sender, "info.line", plugin.info().values(m));
                } else if (args.length < 2 && player != null) {
                    say(sender, "general.no-mine");
                }
                break;
            }
            case "shop": {
                Mine m = here(player, arg(args, 1));
                if (m == null) {
                    if (args.length < 2) {
                        plugin.menus().mines(player, 0);
                    }
                } else if (!m.shop || !plugin.getConfig().getBoolean("shop.enabled", true)) {
                    say(sender, "shop.closed");
                } else if (!player.hasPermission("minesfy.shop")) {
                    say(sender, "general.no-permission");
                } else {
                    plugin.menus().shop(player, m, 0);
                }
                break;
            }
            case "buy":
            case "buyreset":
                buy(sender, player, args, sub.equals("buyreset"));
                break;
            case "buyer":
                if (args.length < 2 || mine(sender, args[1]) != null) {
                    plugin.menus().buyer(player, args.length < 2 ? plugin.store().nearest(player.getLocation(), 32) : plugin.store().mine(args[1]));
                }
                break;
            case "sell": {
                boolean hand = "hand".equals(arg(args, 1));
                if (args.length > 1 && !hand && !args[1].equalsIgnoreCase("all")) {
                    say(sender, "buyer.usage");
                    break;
                }
                plugin.buyer().sell(player, plugin.store().nearest(player.getLocation(), 32), null,
                        hand ? player.getInventory().getHeldItemSlot() : -1);
                break;
            }
            case "balance": {
                Economy e = plugin.shop().economy();
                say(sender, e == null ? "shop.no-economy" : "eco.balance", "player", player.getName(),
                        "balance", e == null ? "" : plugin.shop().money(e, e.balance(player)));
                break;
            }
            case "wand":
                player.getInventory().addItem(plugin.wand().wand());
                say(sender, "wand.given");
                break;
            case "create":
            case "redefine":
                create(player, args, sub.equals("redefine"));
                break;
            case "rename": {
                Mine m = mine(sender, arg(args, 1));
                String name = String.join(" ", Arrays.copyOfRange(args, Math.min(2, args.length), args.length)).trim();
                if (m != null && name.isEmpty()) {
                    say(sender, "edit.rename-usage");
                } else if (m != null) {
                    m.name = name;
                    plugin.store().saveMine(m);
                    plugin.displays().update(m);
                    say(sender, "edit.renamed", "id", m.id, "mine", m.name);
                }
                break;
            }
            case "edit": {
                Mine m = here(player, arg(args, 1));
                if (m != null) {
                    plugin.menus().edit(player, m);
                } else if (args.length < 2) {
                    say(sender, "general.no-mine");
                }
                break;
            }
            case "delete": {
                Mine m = mine(sender, arg(args, 1));
                if (m != null) {
                    plugin.deleteMine(sender, m);
                }
                break;
            }
            case "reset": {
                Mine m = mine(sender, arg(args, 1));
                MineType t = m == null || args.length < 3 ? null : type(sender, args[2]);
                if (m != null && (args.length < 3 || t != null)) {
                    say(sender, plugin.service().reset(m, t) ? "edit.reset-started" : m.types.isEmpty() ? "edit.no-types" : "shop.reset-busy", "mine", m.name);
                }
                break;
            }
            case "resetall":
                for (Mine m : plugin.store().mines()) {
                    plugin.service().reset(m, null);
                }
                say(sender, "edit.reset-started", "mine", "*");
                break;
            case "queue":
                queue(sender, args);
                break;
            case "addtype":
                addType(sender, args);
                break;
            case "type":
                typeCommand(sender, player, args);
                break;
            case "eco":
                eco(sender, args);
                break;
            case "export":
                export(sender, args);
                break;
            case "reload":
                plugin.reloadAll();
                say(sender, "general.reloaded", "mines", String.valueOf(plugin.store().mines().size()), "types", String.valueOf(plugin.store().types().size()));
                break;
            default:
                plugin.messages().sendList(sender, "help.player");
                if (sender.hasPermission("minesfy.admin")) {
                    plugin.messages().sendList(sender, "help.admin");
                }
        }
        return true;
    }

    /** buy mine type [player], buyreset mine [player]. With a player named by an admin or the console that player pays. */
    private void buy(CommandSender sender, Player player, String[] args, boolean reset) {
        Mine m = mine(sender, arg(args, 1));
        MineType t = m == null || reset ? null : type(sender, arg(args, 2));
        if (m == null || !reset && t == null) {
            return;
        }
        int at = reset ? 2 : 3;
        Player buyer = args.length > at && sender.hasPermission("minesfy.admin") ? Bukkit.getPlayerExact(args[at]) : player;
        if (buyer == null) {
            say(sender, args.length > at ? "general.no-player" : "general.player-only");
            return;
        }
        plugin.sched().entity(buyer, () -> {
            if (reset) {
                plugin.shop().buyReset(buyer, m);
            } else {
                plugin.shop().buyType(buyer, m, t);
            }
        });
    }

    /** Free of charge: for shops that take the money themselves, and for giveaways. */
    private void queue(CommandSender sender, String[] args) {
        Mine m = mine(sender, arg(args, 1));
        MineType t = m == null ? null : type(sender, arg(args, 2));
        if (t == null) {
            return;
        }
        String who = args.length > 3 ? args[3] : sender.getName();
        synchronized (m) {
            m.queue.add(new Mine.Order(t.id, who));
        }
        plugin.store().saveState();
        plugin.displays().update(m);
        say(sender, "edit.queued", "type", t.name, "mine", m.name);
    }

    private void create(Player p, String[] args, boolean redefine) {
        String id = arg(args, 1);
        if (id == null || !me.tearsmilk.minesfy.mine.Store.validId(id)) {
            say(p, "edit.bad-id");
            return;
        }
        WandListener.Selection s = plugin.wand().selection(p);
        if (s == null || s.box() == null) {
            say(p, "edit.no-selection");
            return;
        }
        Mine old = plugin.store().mine(id);
        if (old == null == redefine) {
            say(p, redefine ? "general.no-mine" : "edit.exists");
            return;
        }
        long limit = plugin.getConfig().getLong("max-volume", 500000);
        if (s.box().volume() > limit) {
            say(p, "edit.too-big", "limit", String.valueOf(limit));
            return;
        }
        for (Mine other : plugin.store().mines()) {
            if (other != old && other.world.equals(s.world) && other.box.overlaps(s.box())) {
                say(p, "edit.overlaps", "mine", other.name);
                return;
            }
        }
        if (redefine) {
            plugin.redefine(p, old, s.world, s.box());
            return;
        }
        Map<String, Double> types = new LinkedHashMap<>();
        String name = plugin.store().unnamed(id);
        for (int i = 2; i < args.length; i++) { // types first, everything after them is the name
            if (args[i].equalsIgnoreCase("all")) {
                for (MineType t : plugin.store().types()) {
                    if (!t.lumber) {
                        types.put(t.id, 0D);
                    }
                }
            } else {
                MineType t = plugin.store().type(args[i].toLowerCase(Locale.ROOT));
                if (t == null) {
                    name = String.join(" ", Arrays.copyOfRange(args, i, args.length));
                    break;
                }
                types.put(t.id, 0D);
            }
        }
        Mine m = new Mine(id, s.world, s.box());
        m.name = name;
        m.intervalSeconds = Math.max(0, plugin.getConfig().getInt("reset.default-seconds", 600));
        m.threshold = me.tearsmilk.minesfy.mine.Store.threshold(plugin.getConfig().getDouble("reset.default-percent", 20));
        m.look = me.tearsmilk.minesfy.mine.Store.constant(Mine.Look.class, plugin.getConfig().getString("hologram.type"), Mine.Look.LINES);
        m.turn = me.tearsmilk.minesfy.mine.Store.constant(Mine.Turn.class, plugin.getConfig().getString("hologram.turn"), Mine.Turn.FOLLOW);
        if (types.isEmpty()) { // an own type, ready to be filled in the menu
            if (plugin.store().type(id) == null) {
                Map<String, Double> stone = new LinkedHashMap<>();
                stone.put("stone", 100D);
                plugin.createType(p, id, stone);
                plugin.store().saveType(plugin.store().type(id).withName(name));
            }
            types.put(id, 0D);
        }
        m.types = types;
        plugin.store().addMine(m);
        if (plugin.getConfig().getString("region.default", "builtin").equalsIgnoreCase("worldguard")) {
            plugin.setRegion(p, m, Mine.Region.WORLDGUARD);
            plugin.store().saveMine(m);
        }
        say(p, "edit.created", "id", m.id, "mine", m.name);
        plugin.service().reset(m, null);
        plugin.menus().edit(p, m);
    }

    private void addType(CommandSender sender, String[] args) {
        Mine m = mine(sender, arg(args, 1));
        MineType t = m == null ? null : type(sender, arg(args, 2));
        if (t == null) {
            return;
        }
        double chance = 0;
        try {
            chance = args.length > 3 ? Math.max(0, Double.parseDouble(args[3])) : 0;
        } catch (NumberFormatException e) {
            say(sender, "edit.bad-number");
            return;
        }
        Map<String, Double> next = new LinkedHashMap<>(m.types);
        next.put(t.id, chance);
        m.types = next;
        plugin.store().saveMine(m);
        say(sender, "edit.type-added", "type", t.name, "mine", m.name);
    }

    /** type list | create id [rarity] | edit id | delete id */
    private void typeCommand(CommandSender sender, Player player, String[] args) {
        String action = args.length > 1 ? arg(args, 1) : "list";
        String id = arg(args, 2);
        switch (action) {
            case "create":
                if (id == null) {
                    say(sender, "edit.bad-id");
                } else if (plugin.createType(sender, id, null)) {
                    if (args.length > 3) {
                        for (Rarity r : plugin.store().rarities()) {
                            if (r.id.equalsIgnoreCase(args[3])) {
                                plugin.store().saveType(plugin.store().type(id).withRarity(r.id));
                            }
                        }
                    }
                    if (player != null) {
                        plugin.menus().composition(player, id, null);
                    }
                }
                break;
            case "edit":
                if (type(sender, id) != null && player != null) {
                    plugin.menus().composition(player, id, null);
                }
                break;
            case "delete":
                if (type(sender, id) != null) {
                    plugin.store().deleteType(id);
                    say(sender, "edit.type-deleted", "type", id);
                }
                break;
            default:
                for (MineType t : plugin.store().types()) {
                    say(sender, "info.type-line", "id", t.id, "type", t.name, "rarity", plugin.store().rarity(t.rarity).name);
                }
        }
    }

    private void eco(CommandSender sender, String[] args) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
        if (target == null) {
            say(sender, args.length > 2 ? "general.no-player" : "eco.usage");
            return;
        }
        double amount = -1;
        try {
            amount = args.length > 3 ? Double.parseDouble(args[3]) : -1;
        } catch (NumberFormatException ignored) {
            // reported below
        }
        String action = arg(args, 1);
        if (Arrays.asList("give", "take", "set", "balance").contains(action) && eco.closed(target) && !(action.equals("set") && eco.available())) {
            say(sender, "eco.closed", "player", target.getName());
            return;
        }
        boolean ok = action.equals("give") ? eco.deposit(target, amount) : action.equals("take") ? eco.withdraw(target, amount)
                : action.equals("set") ? eco.set(target, amount) : action.equals("balance");
        boolean refused = args.length > 3 && (action.equals("give") || action.equals("take") || action.equals("set"));
        say(sender, ok ? "eco.balance" : refused ? "eco.refused" : "eco.usage", "player", target.getName(), "balance", plugin.shop().money(eco, eco.balance(target)));
    }

    private void export(CommandSender sender, String[] args) {
        MenuExporter.Target target;
        try {
            target = MenuExporter.Target.valueOf(args.length > 1 ? args[1].toUpperCase(Locale.ROOT) : "");
        } catch (IllegalArgumentException e) {
            say(sender, "export.usage");
            return;
        }
        Mine m = mine(sender, arg(args, 2));
        if (m == null) {
            return;
        }
        try {
            say(sender, "export.done", "file", plugin.exporter().export(target, m).getPath());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write the menu: " + e);
            say(sender, "general.error");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("minesfy.admin");
        List<String> out = new ArrayList<>();
        String sub = arg(args, 0);
        if (args.length == 1) {
            out.addAll(PLAYER);
            if (admin) {
                out.addAll(ADMIN);
            }
        } else if (args.length == 2) {
            switch (sub) {
                case "tp":
                case "info":
                case "shop":
                case "buy":
                case "buyreset":
                case "buyer":
                case "edit":
                case "rename":
                case "delete":
                case "reset":
                case "queue":
                case "addtype":
                case "redefine":
                    plugin.store().mines().forEach(m -> out.add(m.id));
                    break;
                case "sell":
                    out.addAll(Arrays.asList("all", "hand"));
                    break;
                case "type":
                    out.addAll(Arrays.asList("list", "create", "edit", "delete"));
                    break;
                case "eco":
                    out.addAll(Arrays.asList("give", "take", "set", "balance"));
                    break;
                case "export":
                    out.addAll(Arrays.asList("deluxemenus", "chestcommands", "economyshopgui"));
                    break;
                default:
            }
        } else if (sub.equals("create") || args.length == 3 && Arrays.asList("buy", "reset", "queue", "addtype", "type").contains(sub)) {
            plugin.store().types().forEach(t -> out.add(t.id));
            if (sub.equals("create")) {
                out.add("all");
            }
        } else if (args.length == 3 && sub.equals("export")) {
            plugin.store().mines().forEach(m -> out.add(m.id));
        } else if (args.length == 3 && sub.equals("eco") || args.length == 4 && (sub.equals("buy") || sub.equals("queue"))) {
            return admin ? null : out;
        } else if (args.length == 4 && sub.equals("type")) {
            plugin.store().rarities().forEach(r -> out.add(r.id));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.startsWith(typed));
        return out;
    }
}
