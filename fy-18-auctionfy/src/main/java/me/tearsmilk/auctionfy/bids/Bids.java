package me.tearsmilk.auctionfy.bids;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.util.Messages;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;

/** Lots that go to whoever bids most: their lines in the lists, the lot view and putting them up. Main thread. */
public final class Bids implements BidActions {

    private final AuctionFyPlugin plugin;

    public Bids(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public List<String> lines(Player viewer, Lot lot) {
        return fill(plugin.messages().rawList("bids.lines"), values(viewer, lot));
    }

    /** In the lot view the first bid is there too. */
    List<String> viewLines(Player viewer, Lot lot) {
        return fill(plugin.messages().rawList("bids.view-lines"), values(viewer, lot));
    }

    String[] values(Player viewer, Lot lot) {
        Lot.Rung top = lot.top();
        String bids = String.valueOf(Ladder.bids(lot));
        return new String[] {
            "seller", lot.sellerName(),
            "left", plugin.left(Math.max(0, lot.ends() - System.currentTimeMillis())),
            "now", plugin.money(lot.now()),
            "start", plugin.money(lot.price()),
            "step", plugin.money(lot.step()),
            "bids", bids,
            "leader", top == null ? plugin.messages().raw("bids.nobody", "-") : top.name(),
            "own", lot.seller().equals(viewer.getUniqueId()) ? plugin.messages().raw("bids.own-lot", "") : top != null && top.who().equals(viewer.getUniqueId())
                    ? plugin.messages().raw("bids.leading", "") : ""
        };
    }

    /**
     * Words filled in; a line that is nothing but one word disappears when that word is empty, one with several lines in it
     * becomes several (as menu lore does it).
     */
    static List<String> fill(List<String> lines, String... values) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            String word = line.matches("\\{[a-z-]+}") ? line.substring(1, line.length() - 1) : null;
            String text = Messages.plurals(line, values);
            for (int i = 0; i + 1 < values.length; i += 2) {
                text = text.replace("{" + values[i] + "}", values[i + 1]);
            }
            if (word != null && text.isEmpty()) {
                continue;
            }
            out.addAll(List.of(text.split("\n", -1)));
        }
        return out;
    }

    @Override
    public void click(Player player, Lot lot, ClickType type) {
        plugin.sound(player, "click");
        new BidView(plugin, this, lot.id()).open(player);
    }

    /** The checks (no Штуковины, start, step, time, limit) are the same for everybody who puts something up: Selling does them. */
    @Override
    public void sell(Player player, long start, long step, long seconds) {
        plugin.selling().bids(player, start, step, seconds);
    }
}
