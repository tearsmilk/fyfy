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
        for (int slot = 37; slot < 44; slot++) { // for places he has earned
            if (!slots.contains(slot)) {
                slots.add(slot);
            }
        }
        double multiplier = offers.multiplier(p);
        Economy economy = offers.economy();
        int i = 0;
        for (OfferRules.Good g : offers.goods(id)) {
            if (i < slots.size()) {
                good(page, slots.get(i++), g, round.id, offers.left(id, g), multiplier, economy);
            }
        }
        long hours = Math.max(1, Math.round((round.end - round.start) / 3_600_000D));
        page.button("clock", 49, Material.CLOCK, null, "hours", String.valueOf(hours), "time", Offers.clock(offers.rest(Clock.now())));
        page.button("back", 53, Material.ARROW, (x, t) -> plugin.menus().open(x));
    }

    private void good(Page page, int slot, OfferRules.Good g, long round, int left, double multiplier, Economy economy) {
        String color = "&" + g.tier.color;
        int many = Math.min(g.tier.bulk, left);
        String one = left == 0 ? "" : line("menu.good.one", color, price(g, 1, multiplier, economy), 1);
        String more = many < 2 ? "" : line("menu.good.many", color, price(g, many, multiplier, economy), many);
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

    private String price(OfferRules.Good g, int amount, double multiplier, Economy economy) {
        return plugin.money(economy, OfferRules.sum(g.price, amount, multiplier));
    }

    private String line(String path, String color, String price, int amount) {
        return offers.files().texts().raw(path, "").replace("{color}", color).replace("{price}", price).replace("{amount}", String.valueOf(amount));
    }
}
