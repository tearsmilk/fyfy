package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.util.Numbers;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /kameshki: the menus. */
public final class PebblesCommand implements TabExecutor {

    private final SystematicPlugin plugin;

    public PebblesCommand(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!(s instanceof Player p)) {
            plugin.messages().send(s, "general.only-players");
            return true;
        }
        if (!plugin.pebbles().isReady()) {
            plugin.messages().send(s, "exchange.closed");
            return true;
        }
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (what) {
            case "" -> plugin.pebbleMenus().main(p);
            case "orders" -> plugin.pebbleMenus().market(p, 0, false);
            case "order" -> {
                int n = a.length > 1 ? Numbers.count(a[1]) : 1;
                long unit = a.length > 2 ? Numbers.cents(a[2]) : plugin.pebbles().exchange().usual();
                if (n < 1 || unit < 0) {
                    plugin.messages().send(p, "ask.number");
                } else {
                    plugin.pebbleMenus().order(p, n, unit); // he sees what it costs first
                }
            }
            default -> plugin.messages().sendList(p, "pebble.help");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return a.length != 1 ? List.of() : Stream.of("orders", "order").filter(w -> w.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
    }
}
