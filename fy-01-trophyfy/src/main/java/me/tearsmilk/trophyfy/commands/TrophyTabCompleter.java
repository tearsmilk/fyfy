package me.tearsmilk.trophyfy.commands;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Tab completion for /trophy. */
public final class TrophyTabCompleter implements TabCompleter {

    private static final List<String> BASE = Arrays.asList(
            "status", "top", "track", "balance", "start", "stop", "give", "remove", "reload", "help");
    private static final List<String> ADMIN = Arrays.asList("start", "stop", "give", "remove", "reload");
    private static final List<String> TOP = Arrays.asList("earned", "steals", "hold");

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>();
            boolean admin = sender.hasPermission("trophyfy.admin");
            for (String sub : BASE) {
                if (!admin && ADMIN.contains(sub)) {
                    continue;
                }
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(sub);
                }
            }
            return out;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("top")) {
                return prefix(TOP, args[1]);
            }
            if (sub.equals("give") || sub.equals("remove") || sub.equals("balance")) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                        names.add(p.getName());
                    }
                }
                return names;
            }
        }
        return new ArrayList<>();
    }

    private static List<String> prefix(List<String> options, String token) {
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.startsWith(token.toLowerCase(Locale.ROOT))) {
                out.add(option);
            }
        }
        return out;
    }
}
