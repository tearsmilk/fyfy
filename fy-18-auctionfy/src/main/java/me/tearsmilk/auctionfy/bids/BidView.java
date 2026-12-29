package me.tearsmilk.auctionfy.bids;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.gui.Goods;
import me.tearsmilk.auctionfy.gui.Icons;
import me.tearsmilk.auctionfy.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** "Просмотр лота": the item, and a snake of cells, each one bid more than the one before. */
final class BidView {

    private static final String MENU = "bids-view";

    private final AuctionFyPlugin plugin;
    private final Bids bids;
    private final long id;
    /** It is over: he goes back once, not every second. */
    private boolean left;

    BidView(AuctionFyPlugin plugin, Bids bids, long id) {
        this.plugin = plugin;
        this.bids = bids;
        this.id = id;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, MENU), 6, true, m -> draw(m, p)));
    }

    /** The snake of menus_bids.yml when it has cells that fit, else the usual one. */
    private List<Integer> snake() {
        List<Integer> own = plugin.icons().slots(MENU + ".cells.slots");
        return own.isEmpty() || own.stream().anyMatch(s -> s < 0 || s >= 54) || new HashSet<>(own).size() != own.size() ? Ladder.SNAKE : own;
    }

    private void draw(Menu m, Player p) {
        Icons icons = plugin.icons();
        Lot lot = plugin.desk().lot(id);
        if (lot == null) {
            if (!left) {
                left = true;
                plugin.sched().entity(p, () -> {
                    plugin.tell(p, "bids.ended", null, 0);
                    plugin.browser().again(p);
                });
            }
            return;
        }
        List<Integer> snake = snake();
        int item = icons.slot(MENU, "item", 4);
        int back = icons.slot(MENU, "back", 45);
        int info = icons.slot(MENU, "info", 53);
        Set<Integer> used = new HashSet<>(snake);
        used.add(item);
        used.add(back);
        used.add(info);
        background(m, p, icons, used);

        m.put(item, Goods.withLines(plugin.goods().icon(lot), p, bids.viewLines(p, lot)), null);
        m.put(back, icons.button(p, MENU, "back", Material.ARROW), (pl, t) -> {
            plugin.sound(pl, "click");
            plugin.browser().again(pl);
        });
        m.put(info, icons.button(p, MENU, "info", Material.BOOK), null);

        long most = plugin.getConfig().getLong("bids.most", 1_000_000_000);
        UUID me = p.getUniqueId();
        boolean mine = lot.seller().equals(me);
        Lot.Rung top = lot.top();
        String now = plugin.money(lot.now());
        String part = String.valueOf(Ladder.part(lot.free(), Ladder.size(snake)));
        int free = lot.free();
        for (Ladder.Cell c : Ladder.cells(lot, most, snake)) {
            String sum = plugin.money(c.sum());
            String index = String.valueOf(c.index() + 1);
            switch (c.state()) {
                case TAKEN -> m.put(c.slot(), icons.button(p, MENU, c.owner().who().equals(me) ? "yours" : "taken", Material.LIME_STAINED_GLASS_PANE,
                        "owner", c.owner().name(), "sum", sum, "now", now, "cell", index, "part", part), null);
                case TOO_MUCH -> m.put(c.slot(), icons.button(p, MENU, "too-much", Material.RED_STAINED_GLASS_PANE, "most", plugin.money(most), "sum", sum, "cell", index), null);
                default -> {
                    String extra = top != null && top.who().equals(me) ? icons.line("bids.raise", "pay", plugin.money(lot.price(me, c.index()))) : "";
                    m.put(c.slot(), icons.button(p, MENU, mine ? "free-own" : "free", Material.GRAY_STAINED_GLASS_PANE, "sum", sum, "cell", index, "part", part, "extra", extra),
                            mine ? null : (pl, t) -> plugin.desk().bid(pl.getUniqueId(), lot.id(), c.index(), free));
                }
            }
        }
    }

    /** The light blue glass behind everything else. */
    private static void background(Menu m, Player p, Icons icons, Set<Integer> used) {
        ItemStack glass = icons.button(p, MENU, "background", Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        for (int slot = 0; slot < m.size(); slot++) {
            if (!used.contains(slot)) {
                m.put(slot, glass.clone(), null);
            }
        }
    }
}
