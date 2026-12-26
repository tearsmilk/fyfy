package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.command.Sub;
import me.tearsmilk.eventyfy.economy.BuiltInEconomy;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.loot.Claim;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/** menu, top, rewards, buy, loot, eco, export. */
final class UiCommands {

    private final EventyFyPlugin plugin;
    private final Menus menus;
    private final Shop shop;
    private final MenuExporter exporter;

    UiCommands(EventyFyPlugin plugin, Menus menus, Shop shop, MenuExporter exporter) {
        this.plugin = plugin;
        this.menus = menus;
        this.shop = shop;
        this.exporter = exporter;
    }

    void register() {
        add("menu", "eventyfy.use", this::menu, (s, a) -> a.length == 1 ? Arrays.asList("shop", "volcanoes", "trees") : null);
        add("top", "eventyfy.use", this::top, (s, a) -> a.length == 1 ? stats() : null);
        add("rewards", "eventyfy.use", this::rewards, (s, a) -> a.length == 1 ? Collections.singletonList("take") : null);
        add("buy", "eventyfy.buy", this::buy, (s, a) -> a.length == 1 ? seeds() : a.length == 2 && s.hasPermission("eventyfy.admin") ? players() : null);
        add("loot", "eventyfy.admin", this::loot, (s, a) -> a.length == 1 ? plugin.loot().tables().ids() : null);
        add("eco", "eventyfy.admin", this::eco, (s, a) -> a.length == 1 ? Arrays.asList("give", "take", "set", "balance") : a.length == 2 ? players() : null);
        add("export", "eventyfy.admin", this::export, (s, a) -> a.length == 1 ? MenuExporter.TARGETS : null);
    }

    private void add(String name, String permission, BiConsumer<CommandSender, String[]> code, BiFunction<CommandSender, String[], Collection<String>> words) {
        plugin.commands().add(new Sub(name, permission) {
            @Override
            public void run(CommandSender sender, String[] args) {
                code.accept(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                Collection<String> all = words.apply(sender, args);
                return all == null ? Collections.emptyList() : new ArrayList<>(all);
            }
        });
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    /** Without a prefix, may have several lines. */
    private void help(CommandSender to, String name) {
        for (String l : plugin.messages().raw("help." + name, name).split("\n")) {
            to.sendMessage(Messages.format(null, l));
        }
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player) {
            return (Player) sender;
        }
        say(sender, "command.players-only");
        return null;
    }

    private static List<String> players() {
        List<String> out = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out;
    }

    private static List<String> stats() {
        List<String> out = new ArrayList<>();
        for (Stats.Stat s : Stats.Stat.values()) {
            out.add(s.key());
        }
        return out;
    }

    private List<String> seeds() {
        List<String> out = new ArrayList<>();
        plugin.loot().seeds().all().forEach(s -> {
            if (s.sold) {
                out.add(s.id);
            }
        });
        return out;
    }

    // ---------------------------------------------------------------- for players

    private void menu(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p != null) {
            String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            if (word.equals("shop")) {
                menus.shop(p, null, 0);
            } else if (word.equals("volcanoes") && menus.has(EventType.VOLCANO)) {
                menus.catalog(p, EventType.VOLCANO, 0);
            } else if (word.equals("trees") && menus.has(EventType.TREE)) {
                menus.catalog(p, EventType.TREE, 0);
            } else {
                menus.main(p);
            }
        }
    }

    private void top(CommandSender sender, String[] args) {
        Stats.Stat stat = args.length == 0 ? null : Stats.Stat.of(args[0]);
        stat = stat == null ? Stats.Stat.LOOT : stat;
        if (sender instanceof Player) {
            menus.top((Player) sender, stat);
            return;
        }
        int n = 0;
        for (Stats.Row r : plugin.stats().top(stat)) {
            if (++n <= 10) {
                sender.sendMessage(plugin.messages().get("top.line", "place", String.valueOf(n), "player", r.name,
                        "stat", plugin.messages().plain("stats." + stat.key()), "value", menus.value(stat, r.value)));
            }
        }
        if (n == 0) {
            say(sender, "top.nobody");
        }
    }

    private void rewards(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) {
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("take")) {
            List<Claim> all = plugin.loot().claims().of(p.getUniqueId());
            if (all.isEmpty()) {
                say(p, "rewards.nothing");
            } else {
                menus.take(p, all);
            }
        } else {
            menus.rewards(p, 0);
        }
    }

    /** buy SEED for oneself; buy SEED PLAYER from the console or by an admin: the named player pays. */
    private void buy(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                menus.shop((Player) sender, null, 0);
            } else {
                help(sender, "buy");
            }
            return;
        }
        Player p;
        if (args.length > 1 && sender.hasPermission("eventyfy.admin")) {
            p = Bukkit.getPlayerExact(args[1]);
            if (p == null) {
                say(sender, "command.no-player", "player", args[1]);
                return;
            }
        } else {
            p = player(sender);
        }
        if (p != null) {
            plugin.sched().with(p, () -> shop.buy(p, args[0].toLowerCase(Locale.ROOT), null));
        }
    }

    // ---------------------------------------------------------------- for admins

    /** loot, loot LIST, loot KIND (its list) */
    private void loot(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) {
            return;
        }
        if (args.length == 0) {
            menus.editor().tables(p, 0);
            return;
        }
        String id = args[0].toLowerCase(Locale.ROOT);
        VolcanoKind kind = menus.editor().has(id) ? null : plugin.kinds().get(id);
        if (kind != null && !kind.tables().isEmpty()) {
            id = kind.tables().iterator().next();
        }
        if (menus.editor().has(id)) {
            menus.editor().table(p, id, 0);
        } else {
            say(p, "editor.no-list", "id", id);
        }
    }

    private void eco(CommandSender sender, String[] args) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length < 2 || !Arrays.asList("give", "take", "set", "balance").contains(word) || args.length < 3 && !word.equals("balance")) {
            help(sender, "eco");
            return;
        }
        // online, or somebody who has been at a volcano; unknown names are not looked up on the net
        Player online = Bukkit.getPlayerExact(args[1]);
        UUID known = online == null ? plugin.stats().find(args[1]) : null;
        if (online == null && known == null) {
            say(sender, "command.no-player", "player", args[1]);
            return;
        }
        OfflinePlayer to = online != null ? online : Bukkit.getOfflinePlayer(known);
        String name = online != null ? online.getName() : args[1];
        boolean ok = true;
        if (!word.equals("balance")) {
            double sum;
            try {
                sum = Double.parseDouble(args[2]);
            } catch (NumberFormatException e) {
                sum = -1;
            }
            if (!(sum >= 0) || sum > 1e12) {
                say(sender, "eco.bad-sum");
                return;
            }
            ok = word.equals("give") ? eco.deposit(to, sum) : word.equals("take") ? eco.withdraw(to, sum) : eco.set(to, sum);
            plugin.io(eco::save);
        }
        String problem = eco.problem(to);
        if (problem != null) { // a balance of 0 would be a lie
            say(sender, problem.equals("broken") ? "eco.broken" : "eco.closed", "player", name);
        } else {
            say(sender, ok ? "eco.balance" : "eco.not-enough", "player", name, "balance", shop.money(eco, eco.balance(to)));
        }
        if (plugin.economy().resolve("default") != eco) {
            say(sender, "eco.not-used");
        }
    }

    private void export(CommandSender sender, String[] args) {
        String target = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!MenuExporter.TARGETS.contains(target)) {
            help(sender, "export");
            return;
        }
        try {
            File f = exporter.export(target);
            say(sender, "export.done", "file", plugin.getDataFolder().getParentFile().toPath().relativize(f.toPath()).toString());
            say(sender, "export.next-" + target);
            if (!shop.open()) {
                say(sender, "export.shop-off");
            }
            if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) {
                say(sender, "export.no-papi");
            }
        } catch (IOException e) {
            plugin.trouble("Export", e);
            say(sender, "export.failed");
        }
    }
}
