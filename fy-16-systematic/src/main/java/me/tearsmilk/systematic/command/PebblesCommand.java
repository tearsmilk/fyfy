package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /kameshki: the menu; the exchange also without it. */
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
        int n = a.length > 1 && a[1].matches("\\d{1,6}") ? Integer.parseInt(a[1]) : 0;
        switch (what) {
            case "" -> plugin.pebbleMenus().main(p);
            case "exchange" -> plugin.pebbleMenus().market(p, 0);
            case "sell" -> {
                long unit = a.length > 2 && a[2].matches("\\d{1,12}([.,]\\d{1,2})?") ? Math.round(Double.parseDouble(a[2].replace(',', '.')) * 100) : 0;
                if (unit > 0) {
                    plugin.pebbles().exchange().sell(p, n, unit);
                } else {
                    plugin.pebbleMenus().sell(p, n > 0 ? n : plugin.pebbles().count(p), plugin.pebbles().exchange().suggested());
                }
            }
            case "buy" -> plugin.pebbleMenus().buy(p, 0, n); // he sees what it costs first
            case "box" -> {
                if (plugin.pebbles().exchange().ledger().box(p.getUniqueId()) == 0) {
                    plugin.messages().send(p, "exchange.box-empty");
                } else if (plugin.pebbles().exchange().empty(p)) {
                    plugin.messages().send(p, "exchange.taken");
                }
            }
            default -> plugin.messages().sendList(p, "pebble.help");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return a.length != 1 ? List.of() : Stream.of("exchange", "sell", "buy", "box").filter(w -> w.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
    }
}
