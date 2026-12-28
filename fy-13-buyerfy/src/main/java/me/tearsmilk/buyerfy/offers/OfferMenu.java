package me.tearsmilk.buyerfy.offers;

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
import java.util.UUID;

/** The page of the special offers. Looks come from offers.yml (menu), texts from offers_LANGUAGE.yml. */
final class OfferMenu {

    private static final int ROWS = 6;
    private final BuyerFyPlugin plugin;
    private final Offers offers;

    OfferMenu(BuyerFyPlugin plugin, Offers offers) {
        this.plugin = plugin;
        this.offers = offers;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(Messages.format(p, offers.files().texts().raw("menu.title", "")), ROWS, true, m -> draw(m, p)));
    }

    private void draw(Menu m, Player p) {
        Page page = new Page(offers.files(), m, p);
        page.panes("frame", Material.WHITE_STAINED_GLASS_PANE);
        page.panes("side", Material.RED_STAINED_GLASS_PANE);
        UUID id = p.getUniqueId();
        SaleBook.Round round = offers.book().round();
        offers.book().seen(id); // the round may have changed while the page is open
        List<Integer> slots = offers.files().settings().getIntegerList("menu.goods");
        Economy economy = offers.economy();
        int i = 0;
        for (OfferRules.Good g : offers.goods(id)) {
            if (i < slots.size()) {
                good(page, p, slots.get(i++), g, round.id, offers.left(id, g), economy);
            }
        }
        long hours = Math.max(1, Math.round((round.end - round.start) / 3_600_000D));
        page.button("clock", 49, Material.CLOCK, null, "hours", String.valueOf(hours), "time", Offers.clock(offers.rest(Clock.now())));
        page.button("back", 53, Material.ARROW, (x, t) -> plugin.menus().open(x));
    }

    private void good(Page page, Player p, int slot, OfferRules.Good g, long round, int left, Economy economy) {
        String color = "&" + g.tier.color;
        int many = Math.min(g.tier.bulk, left);
        String one = left == 0 ? "" : line("menu.good.one", color, price(p, g, 1, economy), 1);
        String more = many < 2 ? "" : line("menu.good.many", color, price(p, g, many, economy), many);
        String over = left > 0 ? "" : line("menu.good.over", color, "", 0);
        page.put(slot, "good", Goods.item(g.key), (x, t) -> {
            if (t.isLeftClick()) {
                offers.sell(x, g.key, round, 1);
            } else if (many >= 2) {
                offers.sell(x, g.key, round, g.tier.bulk);
            }
        }, "color", color, "item", offers.files().name(g.key), "tier", offers.files().texts().raw("tiers." + g.tier.id, g.tier.id), "left", String.valueOf(left),
                "limit", String.valueOf(g.tier.limit), "one", one, "many", more, "over", over);
    }

    private String price(Player p, OfferRules.Good g, int amount, Economy economy) {
        return plugin.money(economy, OfferRules.sum(g.price, amount, offers.multiplier(p, g.key, amount)));
    }

    private String line(String path, String color, String price, int amount) {
        return offers.files().texts().raw(path, "").replace("{color}", color).replace("{price}", price).replace("{amount}", String.valueOf(amount));
    }
}
