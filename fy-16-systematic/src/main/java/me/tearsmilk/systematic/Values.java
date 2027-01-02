package me.tearsmilk.systematic;

import me.tearsmilk.systematic.chest.ChestBook;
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

    /** The name of the rarity of a title, and how many copies a player has; set by the plugin. */
    java.util.function.Function<String, String> titleRarity;
    java.util.function.Function<UUID, Integer> titleCount;
    java.util.function.Supplier<me.tearsmilk.systematic.bourse.Bourse> bourse;

    Values(PebbleMechanic pebbles) {
        this.pebbles = pebbles;
    }

    /** Null = there is no such value. */
    String of(UUID who, String name) {
        switch (name) {
            case "title":
                return me.tearsmilk.systematic.api.Systematic.titles().activeTitle(who);
            case "title_id":
                return me.tearsmilk.systematic.api.Systematic.titles().activeTitleId(who);
            case "title_rarity": {
                String id = me.tearsmilk.systematic.api.Systematic.titles().activeTitleId(who);
                return titleRarity == null || id.isEmpty() ? "" : titleRarity.apply(id);
            }
            case "title_count":
                return titleCount == null || who == null ? "0" : String.valueOf(titleCount.apply(who));
            case "exchange_rate":
                return bourse == null ? "" : String.valueOf(bourse.get().bestRate());
            case "exchange_next":
                return bourse == null ? "" : String.valueOf(bourse.get().nextRate());
            case "exchange_orders":
                return bourse == null ? "" : String.valueOf(bourse.get().orders().size());
            case "credits":
                return String.valueOf(me.tearsmilk.systematic.api.Systematic.credits(who));
            case "pebble_count": {
                Player p = who == null ? null : Bukkit.getPlayer(who);
                return String.valueOf(p == null ? 0 : pebbles.carry().count(p));
            }
            case "trade_count":
                return String.valueOf(who == null ? 0 : pebbles.exchange().ledger().trades().done(who));
            case "pebble_stored":
                return String.valueOf(pebbles.chests().top().stream().filter(x -> x.owner().equals(who)).mapToInt(ChestBook.Place::count).sum());
            default:
                return name.startsWith("pebble_store_") ? String.valueOf(pebbles.stored(name.substring("pebble_store_".length()))) : top(name);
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
}
