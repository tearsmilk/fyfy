package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.title.TitleMechanic;
import me.tearsmilk.systematic.title.TitleMenu;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /tituls: the menu; for admins give and list. */
public final class TitlesCommand implements TabExecutor {

    static final String ADMIN = "systematic.titles.admin";
    private final SystematicPlugin plugin;
    private final TitleMechanic titles;
    private final TitleMenu menu;

    public TitlesCommand(SystematicPlugin plugin, TitleMechanic titles, TitleMenu menu) {
        this.plugin = plugin;
        this.titles = titles;
        this.menu = menu;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission(ADMIN);
        if (admin && what.equals("give") && a.length == 3) {
            OfflinePlayer to = Bukkit.getPlayerExact(a[1]) != null ? Bukkit.getPlayerExact(a[1]) : Bukkit.getOfflinePlayerIfCached(a[1]);
            if (to == null) {
                plugin.messages().send(s, "titles.no-player", "player", a[1]);
            } else if (titles.rules().get(a[2]) == null) {
                plugin.messages().send(s, "titles.no-title", "title", a[2]);
            } else {
                String name = to.getName() == null ? a[1] : to.getName();
                boolean done = titles.give(to.getUniqueId(), name, a[2], "/tituls give by " + s.getName());
                String[] values = titles.values(titles.rules().get(a[2]), a[2]);
                plugin.messages().send(s, done ? "titles.given" : "titles.failed", append(values, "player", name));
                Player p = to.getPlayer();
                if (done && p != null && p != s) {
                    plugin.messages().send(p, "titles.got", values);
                }
            }
        } else if (admin && what.equals("admin") && a.length >= 2 && a[1].equalsIgnoreCase("wipe-return")) {
            if (a.length < 3 || !a[2].equalsIgnoreCase("confirm")) {
                plugin.messages().send(s, "titles.wipe-ask", "count", String.valueOf(titles.book().outstanding().size()));
            } else {
                try {
                    int n = titles.book().returnAll("wipe-return by " + s.getName());
                    plugin.getLogger().info("/tituls admin wipe-return by " + s.getName() + ": " + n + " title tags are in the collections of their last owners again");
                    plugin.messages().send(s, "titles.wipe-done", "count", String.valueOf(n));
                } catch (java.io.IOException e) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "data/titles.txt cannot be written", e);
                    plugin.messages().send(s, "titles.failed");
                }
            }
        } else if (admin && what.equals("list")) {
            plugin.messages().send(s, "titles.list", "ids", String.join(", ", titles.rules().ids()));
        } else if (s instanceof Player p && a.length == 0) {
            menu.open(p);
        } else if (admin) {
            plugin.messages().sendList(s, "titles.help");
        } else if (s instanceof Player p) {
            menu.open(p);
        } else {
            plugin.messages().send(s, "general.only-players");
        }
        return true;
    }

    private static String[] append(String[] values, String... more) {
        String[] out = java.util.Arrays.copyOf(values, values.length + more.length);
        System.arraycopy(more, 0, out, values.length, more.length);
        return out;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission(ADMIN)) {
            return List.of();
        }
        Stream<String> words = switch (a.length) {
            case 1 -> Stream.of("give", "list", "admin");
            case 2 -> a[0].equalsIgnoreCase("give") ? Bukkit.getOnlinePlayers().stream().map(Player::getName) : a[0].equalsIgnoreCase("admin") ? Stream.of("wipe-return") : Stream.empty();
            case 3 -> a[0].equalsIgnoreCase("give") ? titles.rules().ids().stream() : a[0].equalsIgnoreCase("admin") ? Stream.of("confirm") : Stream.empty();
            default -> Stream.empty();
        };
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return words.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
