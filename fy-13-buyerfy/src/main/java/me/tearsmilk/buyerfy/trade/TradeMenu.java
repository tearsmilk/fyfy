package me.tearsmilk.buyerfy.trade;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.gui.Menu;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.till.Page;
import me.tearsmilk.buyerfy.util.Messages;
import me.tearsmilk.buyerfy.util.Tooltips;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The page of trade: ordinary goods on top, special goods below, the refresh in the middle. Looks: trade.yml (menu), texts: trade_LANGUAGE.yml. */
final class TradeMenu {

    private static final int ROWS = 5;
    private final BuyerFyPlugin plugin;
    private final Trade trade;

    TradeMenu(BuyerFyPlugin plugin, Trade trade) {
        this.plugin = plugin;
        this.trade = trade;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(Messages.format(p, trade.texts().raw("menu.title", "")), ROWS, true, m -> draw(m, p)));
    }

    private void draw(Menu m, Player p) {
        Page page = new Page(trade.files(), m, p);
        page.panes("filler", Material.LIGHT_GRAY_STAINED_GLASS_PANE);
        page.panes("accent", Material.RED_STAINED_GLASS_PANE);
        page.panes("white", Material.WHITE_STAINED_GLASS_PANE);
        TradeRules r = trade.rules();
        long now = Clock.now();
        page.button("info", 8, Material.WRITABLE_BOOK, null, "hours", String.valueOf(r.ordinary.hours), "special-hours", String.valueOf(r.special.hours));
        UUID id = p.getUniqueId();
        page.button("refresh", 22, Material.BEDROCK, (x, t) -> { // left: ordinary goods, right: special goods; with shift for amethysts
            boolean shift = t.isShiftClick();
            if (t.isLeftClick()) {
                trade.refresh(x, r.ordinary, shift);
            } else if (t.isRightClick()) {
                trade.refresh(x, r.special, shift);
            }
        }, "pebbles", String.valueOf(trade.cost(id, r.ordinary, false)), "amethysts", String.valueOf(trade.cost(id, r.ordinary, true)),
                "special-pebbles", String.valueOf(trade.cost(id, r.special, false)), "special-amethysts", String.valueOf(trade.cost(id, r.special, true)));
        page.button("multipliers", 36, Material.CHEST, (x, t) -> {
            if (plugin.multipliers() != null) {
                plugin.multipliers().open(x);
            } else {
                soon(x);
            }
        });
        page.button("back", 44, Material.ARROW, (x, t) -> plugin.menus().open(x));
        Economy economy = trade.economy();
        for (TradeRules.Part part : new TradeRules.Part[] {r.ordinary, r.special}) {
            List<TradeRules.Good> goods = trade.goods(id, part);
            List<Integer> places = part.places();
            long round = trade.book(part).round().id;
            String time = plugin.time(trade.rest(part, now));
            for (int i = 0; i < places.size(); i++) {
                int slot = places.get(i);
                if (!trade.open(id, part, i)) {
                    put(m, p, slot, "locked", Page.icon(trade.files().settings().getString("menu.locked.item", "RED_BUNDLE"), Material.CHEST), null,
                            "stages", String.valueOf(part.locked.get(slot)));
                } else if (i < goods.size()) {
                    TradeRules.Good g = goods.get(i);
                    ItemStack icon = Goods.item(g.key);
                    int unit = r.unit;
                    double base = Math.floor(g.price * unit * 100) / 100;
                    double with = trade.price(p, g, unit);
                    put(m, p, slot, part == r.special ? "special" : "good", icon == null ? new ItemStack(Material.PAPER) : icon, (x, t) -> {
                        if (t == ClickType.SHIFT_RIGHT) {
                            trade.buyVolume(x, part, g.key, round);
                            return;
                        }
                        int wish = t == ClickType.SHIFT_LEFT ? Integer.MAX_VALUE : t == ClickType.RIGHT ? 1 : t == ClickType.LEFT ? 64 : 0;
                        if (wish > 0) {
                            trade.sell(x, part, g.key, round, wish);
                        }
                    }, "item", trade.files().name(g.key), "left", String.valueOf(trade.left(id, part, g)), "unit", String.valueOf(unit),
                            "price", plugin.money(economy, base), "with", plugin.money(economy, with), "time", time,
                            "extra", String.valueOf(r.volume(g)), "coins", plugin.money(economy, r.coins ? r.volumeCoins : r.volume(g) * g.price), "n", String.valueOf(r.volumePebbles),
                            "spent", String.valueOf(trade.volumeSpent(id)), "limit", String.valueOf(trade.volumeLimit(id)));
                }
            }
        }
    }

    /** Like a page button, and without the lines the game would add (a bundle says how full it is). */
    private void put(Menu m, Player p, int slot, String name, ItemStack icon, Menu.Click click, String... values) {
        List<String> lore = new ArrayList<>();
        for (String line : trade.texts().rawList("menu." + name + ".lore")) {
            lore.add(Messages.format(p, line, values));
        }
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            me.tearsmilk.buyerfy.util.Translate.name(meta, Messages.format(p, trade.texts().raw("menu." + name + ".name", ""), values));
            me.tearsmilk.buyerfy.util.Translate.lore(meta, lore);
            meta.addItemFlags(ItemFlag.values());
            icon.setItemMeta(meta);
        }
        m.put(slot, Tooltips.hide(icon, plugin.getLogger()), click);
    }

    /** Coin multipliers: the next part, not here yet. */
    private void soon(Player p) {
        plugin.menuListener().open(p, new Menu(Messages.format(p, trade.texts().raw("soon.title", "")), 3, false, m -> {
            for (int i = 0; i < 27; i++) {
                m.put(i, Tooltips.hide(named(new ItemStack(Material.LIGHT_GRAY_STAINED_GLASS_PANE)), plugin.getLogger()), null);
            }
            put(m, p, 13, "soon", new ItemStack(Material.CLOCK), null);
            put(m, p, 22, "back", new ItemStack(Material.ARROW), (x, t) -> open(x));
        }));
    }

    private static ItemStack named(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            item.setItemMeta(meta);
        }
        return item;
    }
}
