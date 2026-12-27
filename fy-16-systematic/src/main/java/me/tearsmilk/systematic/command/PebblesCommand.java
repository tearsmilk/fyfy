package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.chest.ChestBook;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.pebble.Pebble;
import me.tearsmilk.systematic.util.Numbers;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /shtuka: the menus, the top. */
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
            case "stats" -> stats(p);
            case "top" -> {
                List<ChestBook.Place> top = plugin.pebbles().chests().top();
                plugin.messages().send(p, top.isEmpty() ? "top.empty" : "top.title");
                for (int i = 0; i < top.size() && i < 10; i++) {
                    p.sendMessage(Pebble.component(plugin.messages().raw("top.line", "{place}. {player}: {count}").replace("{place}", String.valueOf(i + 1)).replace("{player}", top.get(i).name())
                            .replace("{count}", String.valueOf(top.get(i).count()))));
                }
            }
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

    private void stats(Player p) {
        Ledger.Stats s = plugin.pebbles().exchange().ledger().stats(p.getUniqueId());
        String[] values = {"has", String.valueOf(plugin.pebbles().count(p)), "found", String.valueOf(s.found()), "sold", String.valueOf(s.sold()), "bought", String.valueOf(s.bought()),
                "earned", plugin.cents(s.earned()), "spent", plugin.cents(s.spent())};
        plugin.messages().sendList(p, "pebble.stats", values);
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return a.length != 1 ? List.of() : Stream.of("orders", "order", "top", "stats").filter(w -> w.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
    }
}
