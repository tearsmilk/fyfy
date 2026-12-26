package me.tearsmilk.trophyfy.commands;

import me.tearsmilk.trophyfy.TrophyFyPlugin;
import me.tearsmilk.trophyfy.economy.EconomyService;
import me.tearsmilk.trophyfy.hunt.HuntManager;
import me.tearsmilk.trophyfy.stats.PlayerStats;
import me.tearsmilk.trophyfy.stats.StatsManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** Handles /trophyfy (aliases /trophy, /tf). */
public final class TrophyCommand implements CommandExecutor {

    private static final String ADMIN = "trophyfy.admin";
    private static final String USE = "trophyfy.use";
    private static final String TRACK = "trophyfy.track";

    private final TrophyFyPlugin plugin;

    public TrophyCommand(TrophyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "status":   status(sender);          break;
            case "top":      top(sender, args);        break;
            case "track":    track(sender);            break;
            case "balance":  balance(sender, args);    break;
            case "start":    start(sender);            break;
            case "stop":     stop(sender);             break;
            case "give":     give(sender, args);       break;
            case "remove":   remove(sender, args);     break;
            case "reload":   reload(sender);           break;
            case "help":     help(sender);             break;
            default:
                plugin.messages().send(sender, "general.unknown-command");
        }
        return true;
    }

    private void help(CommandSender sender) {
        plugin.messages().send(sender, "help.header");
        for (String line : plugin.messages().list("help.lines")) {
            sender.sendMessage(line);
        }
    }

    private void status(CommandSender sender) {
        if (!sender.hasPermission(USE)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        HuntManager hunt = plugin.hunt();
        EconomyService eco = plugin.economy();
        plugin.messages().send(sender, "status.header");
        if (!hunt.isRunning()) {
            plugin.messages().send(sender, "status.no-hunt");
        } else if (hunt.bearerCount() == 0) {
            plugin.messages().send(sender, "status.no-bearers");
        } else {
            plugin.messages().send(sender, "status.bearers-line",
                    "count", String.valueOf(hunt.bearerCount()),
                    "players", String.join(", ", hunt.bearerNames()));
        }
        if (sender instanceof Player) {
            PlayerStats s = plugin.stats().peek(((Player) sender).getUniqueId());
            double earned = s == null ? 0D : s.totalEarned();
            int steals = s == null ? 0 : s.steals();
            long hold = s == null ? 0L : s.longestHoldSeconds();
            plugin.messages().send(sender, "status.your-stats",
                    "earned", eco.format(earned), "currency", eco.currencyLabel(),
                    "kills", String.valueOf(steals), "hold", plugin.hunt().time(hold));
        }
    }

    private void top(CommandSender sender, String[] args) {
        if (!sender.hasPermission(USE)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        StatsManager.Category category = StatsManager.Category.from(args.length > 1 ? args[1] : null);
        String catName = plugin.messages().get("top.categories." + category.name().toLowerCase(java.util.Locale.ROOT));
        List<PlayerStats> top = plugin.stats().top(category, 10);
        plugin.messages().send(sender, "top.header", "category", catName);
        if (top.isEmpty()) {
            plugin.messages().send(sender, "top.empty");
            return;
        }
        EconomyService eco = plugin.economy();
        int rank = 1;
        for (PlayerStats s : top) {
            String value;
            switch (category) {
                case STEALS: value = String.valueOf(s.steals()); break;
                case HOLD:   value = plugin.hunt().time(s.longestHoldSeconds()); break;
                default:     value = eco.format(s.totalEarned()) + eco.currencyLabel(); break;
            }
            plugin.messages().send(sender, "top.line",
                    "rank", String.valueOf(rank++), "player", s.name(), "value", value);
        }
    }

    private void track(CommandSender sender) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission(TRACK)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        Player player = (Player) sender;
        if (!plugin.config().compassTracking) {
            plugin.messages().send(sender, "track.none");
            return;
        }
        Player target = plugin.hunt().nearestBearer(player);
        if (target == null) {
            plugin.messages().send(sender, "track.none");
            return;
        }
        player.setCompassTarget(target.getLocation());
        long distance = Math.round(player.getLocation().distance(target.getLocation()));
        plugin.messages().send(sender, "track.success",
                "player", target.getName(), "distance", String.valueOf(distance));
        if (!player.getInventory().contains(org.bukkit.Material.COMPASS)) {
            plugin.messages().send(sender, "track.no-compass");
        }
    }

    private void balance(CommandSender sender, String[] args) {
        if (!sender.hasPermission(USE)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        EconomyService eco = plugin.economy();
        if (!eco.builtInActive()) {
            plugin.messages().send(sender, "economy.builtin-only");
            return;
        }
        if (args.length > 1 && sender.hasPermission(ADMIN)) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.messages().send(sender, "admin.target-not-found");
                return;
            }
            plugin.messages().send(sender, "economy.balance-other",
                    "player", target.getName(),
                    "amount", eco.format(eco.builtIn().balance(target)),
                    "currency", eco.currencyLabel());
            return;
        }
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.player-only");
            return;
        }
        Player player = (Player) sender;
        plugin.messages().send(sender, "economy.balance-self",
                "amount", eco.format(eco.builtIn().balance(player)),
                "currency", eco.currencyLabel());
    }

    private void start(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        HuntManager hunt = plugin.hunt();
        if (hunt.isRunning()) {
            plugin.messages().send(sender, "hunt.already-running");
            return;
        }
        if (!hunt.start()) {
            plugin.messages().send(sender, "hunt.not-enough-players",
                    "min", String.valueOf(plugin.config().minPlayers),
                    "online", String.valueOf(hunt.enoughEligible()));
        }
    }

    private void stop(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        if (!plugin.hunt().stop()) {
            plugin.messages().send(sender, "hunt.not-running");
        }
    }

    private void give(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "general.unknown-command");
            return;
        }
        if (!plugin.hunt().isRunning()) {
            plugin.messages().send(sender, "hunt.not-running");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "admin.target-not-found");
            return;
        }
        if (plugin.hunt().isBearer(target.getUniqueId())) {
            plugin.messages().send(sender, "admin.already-bearer", "player", target.getName());
            return;
        }
        if (!plugin.hunt().assignBearer(target)) {
            plugin.messages().send(sender, "admin.not-eligible", "player", target.getName());
            return;
        }
        plugin.messages().send(sender, "admin.give-success", "player", target.getName());
    }

    private void remove(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "general.unknown-command");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "admin.target-not-found");
            return;
        }
        if (!plugin.hunt().isBearer(target.getUniqueId())) {
            plugin.messages().send(sender, "admin.not-bearer", "player", target.getName());
            return;
        }
        plugin.hunt().confiscate(target);
        plugin.messages().send(sender, "admin.remove-success", "player", target.getName());
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            plugin.messages().send(sender, "general.no-permission");
            return;
        }
        plugin.reloadAll();
        plugin.messages().send(sender, "general.reload");
    }
}
