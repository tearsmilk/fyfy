package me.tearsmilk.systematic;

import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.pebble.PebbleMechanic;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** Numbers for tabs, scoreboards and PlaceholderAPI. */
final class Values {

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
            case "pebble_for_sale":
                return String.valueOf(ledger.offers().stream().mapToInt(Ledger.Offer::left).sum());
            case "pebble_price_min":
                return price(ledger.lowest());
            case "pebble_price_avg24h":
                return price(ledger.average(System.currentTimeMillis()));
            case "pebble_price_last": {
                List<Ledger.Sale> last = ledger.lastSales(1);
                return price(last.isEmpty() ? 0 : last.get(0).unit());
            }
            default:
                return null;
        }
    }

    private static String price(long cents) {
        return cents == 0 ? "-" : cents % 100 == 0 ? String.valueOf(cents / 100) : String.valueOf(cents / 100D);
    }
}
