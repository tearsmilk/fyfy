package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.gui.Goods;
import me.tearsmilk.auctionfy.gui.Icons;
import me.tearsmilk.auctionfy.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** "Покупка предмета" by the piece: [-10][-1][the item xN][+1][+10]; a click on the item buys. */
final class BuyPieces {

    static final String MENU = "market-pieces";

    private final Market market;
    private final AuctionFyPlugin plugin;
    private final long id;
    private int n = 1;
    private boolean done;

    BuyPieces(Market market, long id) {
        this.market = market;
        this.plugin = market.plugin();
        this.id = id;
    }

    void open(Player p) {
        plugin.menuListener().open(p, Menu.hopper(plugin.icons().title(p, MENU), true, m -> draw(m, p)));
    }

    private void draw(Menu m, Player p) {
        Lot lot = plugin.desk().lot(id);
        if (lot == null || done || !MarketRules.pieces(lot)) {
            if (!done) {
                done = true;
                plugin.sched().entity(p, () -> {
                    market.refuse(p, lot == null ? "gone" : "changed");
                    plugin.browser().again(p);
                });
            }
            return;
        }
        n = MarketRules.pieces(n, 0, lot.amount()); // somebody else may have bought some meanwhile
        int count = n;
        Icons icons = plugin.icons();
        String[] values = market.values(lot, "n", String.valueOf(count), "max", String.valueOf(lot.amount()), "sum", plugin.money(lot.cost(count)));
        change(m, p, lot, "minus-10", 0, -10, Material.RED_STAINED_GLASS_PANE, values);
        change(m, p, lot, "minus-1", 1, -1, Material.RED_STAINED_GLASS_PANE, values);
        change(m, p, lot, "plus-1", 3, 1, Material.LIME_STAINED_GLASS_PANE, values);
        change(m, p, lot, "plus-10", 4, 10, Material.LIME_STAINED_GLASS_PANE, values);
        ItemStack icon = plugin.goods().icon(lot);
        icon = icon.asQuantity(Math.max(1, Math.min(count, icon.getMaxStackSize())));
        m.put(icons.slot(MENU, "item", 2), Goods.withLines(icon, p, MarketText.fill(plugin.messages().rawList("market.pieces-lore"), values)), (pl, t) -> {
            if (!done) {
                done = true;
                market.buy(pl, lot, count);
            }
        });
    }

    private void change(Menu m, Player p, Lot lot, String button, int def, int by, Material look, String[] values) {
        m.put(plugin.icons().slot(MENU, button, def), plugin.icons().button(p, MENU, button, look, values), (pl, t) -> {
            int before = n;
            n = MarketRules.pieces(n, by, lot.amount());
            plugin.sound(pl, n == before ? "refused" : by > 0 ? by > 1 ? "plus-10" : "plus-1" : by < -1 ? "minus-10" : "minus-1");
        });
    }
}
