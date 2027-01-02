package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.core.Lot;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** What the core asks the market (lots with a price) for. Main thread. */
public interface MarketActions {

    /** The lines below the item in the lists, raw ({#accent} and so on). A line may be empty. */
    List<String> lines(Player viewer, Lot lot);

    /** A click on a lot in the main menu. {@code plugin.browser().again(p)} leads back to it. */
    void click(Player player, Lot lot, ClickType type);

    /** /ah sell PRICE [full] with what is in his hand. */
    void sell(Player player, long price, boolean full);

    /** /ah sell auto */
    void sellAuto(Player player);
}
