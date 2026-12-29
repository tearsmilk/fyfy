package me.tearsmilk.buyerfy.gui;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** The first page of the buyer: its sections, useful information and the daily deal. */
public final class Hub {

    static final int ROWS = 5;

    private final BuyerFyPlugin plugin;

    public Hub(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "hub"), ROWS, true, m -> draw(m, p)));
    }

    private void button(Menu m, Player p, String button, int slot, Material icon, Menu.Click click, String... values) {
        int at = plugin.icons().slot("hub", button, slot);
        if (at >= 0) {
            m.put(at, plugin.icons().button(p, "hub", button, icon, values), click);
        }
    }

    private void draw(Menu m, Player p) {
        int[] all = new int[ROWS * 9];
        for (int i = 0; i < all.length; i++) {
            all[i] = i;
        }
        plugin.icons().panes(m, p, "hub.filler", Material.LIGHT_GRAY_STAINED_GLASS_PANE, all);
        plugin.icons().panes(m, p, "hub.corner", Material.WHITE_STAINED_GLASS_PANE, 0, 1, 7, 37, 43);
        plugin.icons().panes(m, p, "hub.accent", Material.RED_STAINED_GLASS_PANE, 9, 17, 18, 26, 27, 35);
        button(m, p, "info", 8, Material.WRITABLE_BOOK, null);
        button(m, p, "trade", 13, Material.GOLD_INGOT, (pl, t) -> plugin.menus().trade(pl));
        button(m, p, "stages", 20, Material.SPAWNER, (pl, t) -> {
            if (plugin.stages() != null) {
                plugin.stages().open(pl);
            } else {
                soon(pl, "stages");
            }
        });
        if (plugin.dailyDeal().on()) {
            button(m, p, "daily", 24, Material.ITEM_FRAME, null, plugin.dailyDeal().values(p));
        }
        button(m, p, "offers", 31, Material.CHEST, (pl, t) -> {
            if (plugin.offers() != null) {
                plugin.offers().open(pl);
            } else {
                soon(pl, "offers");
            }
        });
        button(m, p, "black", 36, Material.CHEST, (pl, t) -> {
            if (plugin.black() != null) {
                plugin.black().open(pl);
            } else {
                soon(pl, "black");
            }
        });
        button(m, p, "close", 44, Material.ARROW, (pl, t) -> pl.closeInventory());
    }

    /** A section that is not open yet. */
    private void soon(Player p, String section) {
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "soon", "section", org.bukkit.ChatColor.stripColor(me.tearsmilk.buyerfy.util.Messages.format(p, plugin.messages().raw("gui.hub." + section + ".name", section)))), 3, false, m -> {
            int[] all = new int[27];
            for (int i = 0; i < all.length; i++) {
                all[i] = i;
            }
            plugin.icons().panes(m, p, "hub.filler", Material.LIGHT_GRAY_STAINED_GLASS_PANE, all);
            plugin.icons().panes(m, p, "hub.corner", Material.WHITE_STAINED_GLASS_PANE, 0, 8, 18, 26);
            int at = plugin.icons().slot("soon", "info", 13);
            m.put(at, plugin.icons().button(p, "soon", "info", Material.CLOCK, "section", plugin.messages().raw("gui.hub." + section + ".name", section)), null);
            int back = plugin.icons().slot("soon", "back", 22);
            m.put(back, plugin.icons().button(p, "soon", "back", Material.ARROW), (pl, t) -> open(pl));
        }));
    }
}
