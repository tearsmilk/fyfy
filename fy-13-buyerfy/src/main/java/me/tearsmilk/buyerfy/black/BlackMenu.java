package me.tearsmilk.buyerfy.black;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.gui.Menu;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.till.Page;
import me.tearsmilk.buyerfy.till.SaleBook;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The page of the black market: one category at a time. */
final class BlackMenu {

    private static final int ROWS = 6;
    private final BuyerFyPlugin plugin;
    private final Black black;
    /** Which category somebody has looked at last. */
    private final Map<UUID, Integer> shown = new ConcurrentHashMap<>();

    BlackMenu(BuyerFyPlugin plugin, Black black) {
        this.plugin = plugin;
        this.black = black;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(Messages.format(p, black.files().texts().raw("menu.title", "")), ROWS, true, m -> draw(m, p)));
    }

    private void draw(Menu m, Player p) {
        Page page = new Page(black.files(), m, p);
        page.panes("frame", Material.WHITE_STAINED_GLASS_PANE);
        page.panes("side", Material.RED_STAINED_GLASS_PANE);
        UUID id = p.getUniqueId();
        long now = Clock.now();
        SaleBook book = black.book();
        book.seen(id); // from now on his goods stay until the week is over
        long round = book.round().id;
        BlackRules.Category c = black.rules().category(shown.getOrDefault(id, 0));
        List<Integer> slots = black.files().settings().getIntegerList("menu.goods");
        Economy economy = black.economy();
        int i = 0;
        for (BlackRules.Good g : black.goods(id, c)) {
            if (i == slots.size()) {
                break;
            }
            SaleBook.Tally his = book.sold(id, g.key);
            SaleBook.Tally all = book.total(g.key, 0);
            page.put(slots.get(i++), "good", Goods.item(g.key), (x, t) -> black.sell(x, g.key, round, t.isLeftClick() ? Integer.MAX_VALUE : BlackRules.STACK), "item", black.files().name(g.key),
                    "price", plugin.money(economy, black.sum(p, g, BlackRules.STACK)), "part", String.valueOf(Math.round(black.rules().part(g, his.earned) * 100)),
                    "sold", BuyerFyPlugin.number(his.amount), "earned", plugin.money(economy, his.earned),
                    "day", plugin.money(economy, book.total(g.key, now - Black.DAY + 3_600_000L).earned), "total", BuyerFyPlugin.number(all.amount), "total-earned", plugin.money(economy, all.earned));
        }
        page.button("info", 8, Material.WRITABLE_BOOK, null, "count", String.valueOf(black.rules().categories.size()));
        page.button("category", 49, Page.icon(c.icon, Material.CHEST), (x, t) -> shown.merge(id, t.isLeftClick() ? 1 : -1, Integer::sum),
                "category", black.files().texts().raw("categories." + c.id, c.id), "time", black.time(black.rest(now)));
        page.button("back", 53, Material.ARROW, (x, t) -> plugin.menus().open(x));
    }
}
