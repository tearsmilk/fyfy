package me.tearsmilk.systematic;

import me.tearsmilk.systematic.chest.ChestBook;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.pebble.PebbleMechanic;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Numbers for tabs, scoreboards and PlaceholderAPI. */
final class Values {

    private static final Pattern TOP = Pattern.compile("pebble_top_(\\d{1,3})_(name|count)");
    private final PebbleMechanic pebbles;

    Values(PebbleMechanic pebbles) {
        this.pebbles = pebbles;
    }

    /** Null = there is no such value. Prices are "-" while there is none. */
    String of(UUID who, String name) {
        Ledger ledger = pebbles.exchange().ledger();
        switch (name) {
            case "pebble_count": {
                Player p = who == null ? null : Bukkit.getPlayer(who);
                return String.valueOf(p == null ? 0 : pebbles.carry().count(p));
            }
            case "pebble_wanted":
                return String.valueOf(ledger.orders().stream().mapToInt(Ledger.Order::left).sum());
            case "pebble_price_max":
                return price(ledger.orders().stream().mapToLong(Ledger.Order::unit).max().orElse(0));
            case "pebble_price_min":
                return price(ledger.orders().stream().mapToLong(Ledger.Order::unit).min().orElse(0));
            case "pebble_price_avg24h":
                return price(ledger.average(System.currentTimeMillis()));
            case "pebble_price_last": {
                List<Ledger.Sale> last = ledger.lastSales(1);
                return price(last.isEmpty() ? 0 : last.get(0).unit());
            }
            case "pebble_stored":
                return String.valueOf(pebbles.chests().top().stream().filter(x -> x.owner().equals(who)).mapToInt(ChestBook.Place::count).sum());
            default:
                return top(name);
        }
    }

    /** pebble_top_1_name, pebble_top_1_count, up to 100. */
    private String top(String name) {
        Matcher m = TOP.matcher(name);
        if (!m.matches()) {
            return null;
        }
        List<ChestBook.Place> top = pebbles.chests().top();
        int i = Integer.parseInt(m.group(1)) - 1;
        boolean names = m.group(2).equals("name");
        return i < 0 || i >= top.size() ? names ? "-" : "0" : names ? top.get(i).name() : String.valueOf(top.get(i).count());
    }

    private static String price(long cents) {
        return cents == 0 ? "-" : cents % 100 == 0 ? String.valueOf(cents / 100) : String.valueOf(cents / 100D);
    }
}
