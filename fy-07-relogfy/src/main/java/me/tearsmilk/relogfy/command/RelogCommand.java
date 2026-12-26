package me.tearsmilk.relogfy.command;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.economy.BuiltInEconomy;
import me.tearsmilk.relogfy.stats.Stats;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /relog */
public final class RelogCommand implements TabExecutor {

    private static final int TOP_LINES = 10;

    private final RelogFyPlugin plugin;

    public RelogCommand(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean refused(CommandSender sender, String node) {
        if (sender.hasPermission("relogfy." + node)) {
            return false;
        }
        plugin.messages().send(sender, "command.no-permission");
        return true;
    }

    private Player online(CommandSender sender, String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) {
            plugin.messages().send(sender, "command.no-player", "player", name);
        }
        return player;
    }

    private void usage(CommandSender sender, String command) {
        plugin.messages().send(sender, "command.usage", "usage", plugin.messages().plain("command.usages." + command));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        String sub = a.length == 0 ? (sender instanceof Player ? "info" : "help") : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help":
                plugin.messages().sendList(sender, "command.help");
                if (sender.hasPermission("relogfy.admin")) {
                    plugin.messages().sendList(sender, "command.help-admin");
                }
                break;
            case "info":
                info(sender, a);
                break;
            case "top":
                top(sender, a);
                break;
            case "pvp":
                pvp(sender);
                break;
            case "tag":
                tag(sender, a);
                break;
            case "untag":
                untag(sender, a);
                break;
            case "eco":
                eco(sender, a);
                break;
            case "reload":
                if (!refused(sender, "reload")) {
                    plugin.reloadAll();
                    plugin.messages().send(sender, "command.reloaded");
                }
                break;
            default:
                plugin.messages().send(sender, "command.unknown");
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private void info(CommandSender sender, String[] a) {
        OfflinePlayer target;
        if (a.length > 1 && !a[1].equalsIgnoreCase(sender.getName())) {
            if (refused(sender, "info.others")) {
                return;
            }
            target = Bukkit.getPlayerExact(a[1]);
            if (target == null) {
                target = Bukkit.getOfflinePlayer(a[1]);
                if (!target.hasPlayedBefore()) {
                    plugin.messages().send(sender, "command.no-player", "player", a[1]);
                    return;
                }
            }
        } else if (sender instanceof Player) {
            if (refused(sender, "info")) {
                return;
            }
            target = (Player) sender;
        } else {
            plugin.messages().send(sender, "command.only-player");
            return;
        }
        UUID id = target.getUniqueId();
        sender.sendMessage(plugin.messages().get("command.info.header", "player", String.valueOf(target.getName())));
        Tag tag = plugin.combat().get(id);
        sender.sendMessage(tag == null ? plugin.messages().get("command.info.free")
                : plugin.messages().get("command.info.in-combat", plugin.combat().values(tag)));
        int newbie = plugin.newbies().minutesLeft(id);
        if (newbie > 0) {
            sender.sendMessage(plugin.messages().get("command.info.newbie", "time", String.valueOf(newbie)));
        }
        sender.sendMessage(plugin.messages().get("command.info.stats",
                "kills", String.valueOf(plugin.stats().get(id, Stats.Kind.KILLS)),
                "deaths", String.valueOf(plugin.stats().get(id, Stats.Kind.DEATHS)),
                "logs", String.valueOf(plugin.stats().get(id, Stats.Kind.LOGS)),
                "kd", plugin.ratio(id)));
    }

    private void top(CommandSender sender, String[] a) {
        if (refused(sender, "top")) {
            return;
        }
        Stats.Kind kind = a.length > 1 ? Stats.Kind.of(a[1]) : Stats.Kind.KILLS;
        if (kind == null) {
            usage(sender, "top");
            return;
        }
        sender.sendMessage(plugin.messages().get("command.top." + kind.key()));
        List<Stats.Row> rows = plugin.stats().top(kind, TOP_LINES);
        if (rows.isEmpty()) {
            sender.sendMessage(plugin.messages().get("command.top.empty"));
        }
        for (int i = 0; i < rows.size(); i++) {
            sender.sendMessage(plugin.messages().get("command.top.line", "place", String.valueOf(i + 1),
                    "player", rows.get(i).name, "value", String.valueOf(rows.get(i).value)));
        }
    }

    private void pvp(CommandSender sender) {
        if (refused(sender, "pvp")) {
            return;
        }
        if (!(sender instanceof Player) || plugin.newbies().minutesLeft(((Player) sender).getUniqueId()) == 0) {
            plugin.messages().send(sender, "command.pvp-none");
            return;
        }
        plugin.stats().acceptPvp(((Player) sender).getUniqueId(), sender.getName());
        plugin.messages().send(sender, "command.pvp-given-up");
    }

    private void tag(CommandSender sender, String[] a) {
        if (refused(sender, "tag")) {
            return;
        }
        if (a.length < 2) {
            usage(sender, "tag");
            return;
        }
        Player player = online(sender, a[1]);
        if (player == null) {
            return;
        }
        Player opponent = null;
        int seconds = 0;
        for (int i = 2; i < a.length; i++) {
            Integer number = number(a[i]);
            if (number != null && i == a.length - 1) {
                seconds = number;
            } else {
                opponent = online(sender, a[i]);
                if (opponent == null) {
                    return;
                }
            }
        }
        Player enemy = opponent;
        int time = seconds;
        plugin.sched().run(player, () -> {
            boolean done = plugin.combat().tag(player, enemy == null ? null : enemy.getUniqueId(),
                    enemy == null ? null : enemy.getName(), TagCause.COMMAND, time);
            Tag tag = plugin.combat().get(player.getUniqueId());
            plugin.messages().send(sender, done ? "command.tagged" : "command.tag-refused", "player", player.getName(),
                    "time", tag == null ? "0" : String.valueOf(tag.secondsLeft()));
        });
    }

    private void untag(CommandSender sender, String[] a) {
        if (refused(sender, "untag")) {
            return;
        }
        if (a.length < 2) {
            usage(sender, "untag");
            return;
        }
        if (a[1].equalsIgnoreCase("all")) {
            boolean any = false;
            for (Tag tag : plugin.combat().all()) {
                Player player = Bukkit.getPlayer(tag.id);
                if (player != null) {
                    any = true;
                    free(sender, player);
                }
            }
            if (!any) {
                plugin.messages().send(sender, "command.nobody-tagged");
            }
            return;
        }
        Player player = online(sender, a[1]);
        if (player != null) {
            free(sender, player);
        }
    }

    private void free(CommandSender sender, Player player) {
        plugin.sched().run(player, () -> plugin.messages().send(sender,
                plugin.combat().untag(player, RelogUntagEvent.Reason.COMMAND) ? "command.untagged" : "command.not-tagged",
                "player", player.getName()));
    }

    @SuppressWarnings("deprecation")
    private void eco(CommandSender sender, String[] a) {
        if (refused(sender, "eco")) {
            return;
        }
        String action = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        boolean show = action.equals("balance");
        if (a.length < (show ? 3 : 4) || !Arrays.asList("give", "take", "set", "balance").contains(action)) {
            usage(sender, "eco");
            return;
        }
        OfflinePlayer target = Bukkit.getPlayerExact(a[2]);
        if (target == null) {
            target = Bukkit.getOfflinePlayer(a[2]);
            if (!target.hasPlayedBefore()) {
                plugin.messages().send(sender, "command.no-player", "player", a[2]);
                return;
            }
        }
        BuiltInEconomy money = plugin.economy().builtIn();
        if (money.closed(target) && !(action.equals("set") && money.available())) {
            plugin.messages().send(sender, "command.eco-closed", "player", a[2]);
            return;
        }
        if (!show) {
            double amount;
            try {
                amount = Double.parseDouble(a[3]);
            } catch (NumberFormatException e) {
                amount = -1D;
            }
            boolean valid = amount >= 0D && !Double.isInfinite(amount);
            boolean done = valid && (action.equals("give") ? money.deposit(target, amount)
                    : action.equals("take") ? money.withdraw(target, amount) : money.set(target, amount));
            if (!done) {
                plugin.messages().send(sender, "command.eco-failed");
                return;
            }
        }
        plugin.messages().send(sender, "command.eco-done", "player", a[2],
                "money", plugin.money().format(money.balance(target), "builtin"));
    }

    private static Integer number(String text) {
        try {
            return Math.max(1, Integer.parseInt(text));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.add("help");
            for (String s : new String[] {"info", "top", "pvp", "tag", "untag", "eco", "reload"}) {
                if (sender.hasPermission("relogfy." + s)) {
                    out.add(s);
                }
            }
        } else {
            String sub = a[0].toLowerCase(Locale.ROOT);
            boolean eco = sub.equals("eco") && sender.hasPermission("relogfy.eco");
            if (sub.equals("top") && a.length == 2) {
                out.addAll(Arrays.asList("kills", "deaths", "logs"));
            } else if (eco && a.length == 2) {
                out.addAll(Arrays.asList("give", "take", "set", "balance"));
            } else if (eco && a.length == 3 || sub.equals("info") && a.length == 2 && sender.hasPermission("relogfy.info.others")
                    || sub.equals("tag") && a.length <= 3 && sender.hasPermission("relogfy.tag")) {
                return null; // names of online players
            } else if (sub.equals("untag") && a.length == 2 && sender.hasPermission("relogfy.untag")) {
                out.add("all");
                for (Tag tag : plugin.combat().all()) {
                    out.add(tag.name);
                }
            } else if (sub.equals("tag") && a.length == 4 && sender.hasPermission("relogfy.tag")) {
                out.addAll(Arrays.asList("10", "20", "60"));
            }
        }
        String start = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(start));
        Collections.sort(out);
        return out;
    }
}
