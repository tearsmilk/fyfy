package me.tearsmilk.auctionfy.bids;

import me.tearsmilk.auctionfy.core.Lot;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** What the core asks the bids for. Main thread. */
public interface BidActions {

    /** The lines below the item in the lists, raw ({#accent} and so on). A line may be empty. */
    List<String> lines(Player viewer, Lot lot);

    /** A click on a lot in the main menu. {@code plugin.browser().again(p)} leads back to it. */
    void click(Player player, Lot lot, ClickType type);

    /** /ah sell START STEP [TIME] with what is in his hand. @param seconds 0 = as long as usual */
    void sell(Player player, long start, long step, long seconds);
}
