package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.Credits;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /credits: his own; for admins give and take, also from the console and for players who are away. */
public final class CreditsCommand implements TabExecutor {

    static final String ADMIN = "systematic.credits.admin";
    private final SystematicPlugin plugin;
    private final Credits credits;

    public CreditsCommand(SystematicPlugin plugin, Credits credits) {
        this.plugin = plugin;
        this.credits = credits;
    }

    private void say(CommandSender s, String path, String... values) {
        plugin.messages().send(s, path, values);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission(ADMIN);
        if (a.length == 0) {
            if (s instanceof Player p) {
                String n = String.valueOf(credits.balance(p.getUniqueId()));
                say(s, "credits.own", "n", n);
            } else {
                plugin.messages().sendList(s, "credits.help");
            }
            return true;
        }
        if (!admin || !(what.equals("give") || what.equals("take")) || a.length != 3) {
            if (admin) {
                plugin.messages().sendList(s, "credits.help");
            } else {
                say(s, "credits.own", "n", s instanceof Player p ? String.valueOf(credits.balance(p.getUniqueId())) : "0");
            }
            return true;
        }
        long n = a[2].matches("\\d{1,12}") ? Long.parseLong(a[2]) : 0;
        if (n < 1) {
            say(s, "credits.bad-number", "text", a[2]);
            return true;
        }
        OfflinePlayer to = who(a[1]);
        if (to == null) {
            say(s, "credits.no-player", "player", a[1]);
            return true;
        }
        String name = to.getName() == null ? a[1] : to.getName();
        String reason = "/credits " + what + " by " + s.getName();
        long now = what.equals("give") ? credits.give(to.getUniqueId(), name, n, reason) : credits.take(to.getUniqueId(), name, n, reason);
        String count = String.valueOf(n);
        if (now < 0) {
            say(s, what.equals("take") && credits.balance(to.getUniqueId()) < n ? "credits.not-so-many" : "credits.failed", "player", name, "n", count,
                    "has", String.valueOf(credits.balance(to.getUniqueId())));
            return true;
        }
        say(s, what.equals("give") ? "credits.given" : "credits.taken", "player", name, "n", count, "has", String.valueOf(now));
        Player p = to.getPlayer();
        if (p != null && p != s) {
            say(p, what.equals("give") ? "credits.got" : "credits.lost", "n", count, "has", String.valueOf(now));
        }
        return true;
    }

    /** Here, or was here once. */
    private static OfflinePlayer who(String name) {
        Player here = Bukkit.getPlayerExact(name);
        return here != null ? here : Bukkit.getOfflinePlayerIfCached(name);
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission(ADMIN)) {
            return List.of();
        }
        Stream<String> words = switch (a.length) {
            case 1 -> Stream.of("give", "take");
            case 2 -> Bukkit.getOnlinePlayers().stream().map(Player::getName);
            default -> Stream.empty();
        };
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return words.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
