package me.tearsmilk.buyerfy.api;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.sell.Seller;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** For other plugins. Everything may be called from any thread unless it says otherwise. */
public final class BuyerFyApi {

    private BuyerFyApi() {}

    private static BuyerFyPlugin plugin() {
        return JavaPlugin.getPlugin(BuyerFyPlugin.class);
    }

    /** Price of one piece now by the names of items.yml, without the multiplier of a player. */
    public static Map<String, Double> prices() {
        return plugin().market().prices(false);
    }

    /** The goods of this week and their price, the same for everybody. */
    public static Map<String, Double> seasonPrices() {
        return plugin().market().prices(true);
    }

    /** The name this item has in items.yml, or null when the buyer does not know it. */
    public static String name(ItemStack item) {
        List<Goods> found = plugin().matcher().find(item);
        return found.isEmpty() ? null : found.get(0).key;
    }

    /** What the player would get for this stack now, 0 = nothing. His limits are not looked at. */
    public static double worth(Player player, ItemStack item) {
        String name = name(item);
        return name == null ? 0 : plugin().market().quote(name, false, player.getUniqueId(), plugin().seller().rank(player), item.getAmount(), Clock.now());
    }

    /** As if he had used /buyerfy sell all. On the thread of the player. @return whether something was sold */
    public static boolean sellAll(Player player) {
        return plugin().seller().sell(player, Seller.Ask.everything(false));
    }

    /** Rank and boosters. On the thread of the player. */
    public static double multiplier(Player player) {
        return plugin().market().multiplier(player.getUniqueId(), plugin().seller().rank(player), Clock.now());
    }

    /** @param player null = everybody. @param minutes 0 = take the booster away */
    public static void boost(UUID player, double multiplier, double minutes) {
        plugin().market().boost(player == null ? Market.ALL : player, multiplier, minutes, Clock.now());
    }

    /** Milliseconds until the prices change, 0 = never. */
    public static long untilRotation() {
        return plugin().market().rotationTime(Clock.now());
    }

    /** Milliseconds until the seasonal goods change. */
    public static long untilSeason() {
        return plugin().market().seasonTime(Clock.now());
    }
}
