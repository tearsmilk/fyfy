package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.gui.Goods;
import me.tearsmilk.auctionfy.gui.Icons;
import me.tearsmilk.auctionfy.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** "Покупка предмета": buy on the left, the item in the middle, cancel on the right. */
final class BuyWhole {

    static final String MENU = "market-buy";
    static final List<Integer> BUY = List.of(0, 1, 2, 9, 10, 11, 18, 19, 20);
    static final List<Integer> CANCEL = List.of(6, 7, 8, 15, 16, 17, 24, 25, 26);

    private final Market market;
    private final AuctionFyPlugin plugin;
    private final long id;
    /** One click buys once, and a lot that is gone sends him back once. */
    private boolean done;

    BuyWhole(Market market, long id) {
        this.market = market;
        this.plugin = market.plugin();
        this.id = id;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, MENU), 3, true, m -> draw(m, p)));
    }

    /** The places from menus_market.yml when they fit, else the usual ones. */
    static List<Integer> places(List<Integer> own, List<Integer> def, int size) {
        return own.isEmpty() || own.stream().anyMatch(s -> s < 0 || s >= size) ? def : own;
    }

    private void draw(Menu m, Player p) {
        Lot lot = plugin.desk().lot(id);
        if (lot == null || done) {
            if (!done) {
                done = true;
                plugin.sched().entity(p, () -> {
                    market.refuse(p, "gone");
                    plugin.browser().again(p);
                });
            }
            return;
        }
        Icons icons = plugin.icons();
        String price = plugin.money(lot.price());
        String n = String.valueOf(lot.amount());
        icons.rest(m, p, MENU, "middle", Material.GRAY_STAINED_GLASS_PANE, 0); // the buttons come on top
        for (int s : places(icons.slots(MENU + ".buy.slots"), BUY, m.size())) {
            m.put(s, icons.button(p, MENU, "buy", Material.LIME_STAINED_GLASS_PANE, "price", price, "amount", n), (pl, t) -> {
                if (!done) {
                    done = true;
                    market.buy(pl, lot, lot.amount());
                }
            });
        }
        for (int s : places(icons.slots(MENU + ".cancel.slots"), CANCEL, m.size())) {
            m.put(s, icons.button(p, MENU, "cancel", Material.RED_STAINED_GLASS_PANE), (pl, t) -> {
                done = true;
                plugin.sound(pl, "click");
                plugin.browser().again(pl);
            });
        }
        m.put(icons.slot(MENU, "item", 13), Goods.withLines(plugin.goods().icon(lot), p, market.confirmLines(lot)), null);
    }
}
