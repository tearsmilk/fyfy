package me.tearsmilk.systematic.trade;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.exchange.TradeBook;
import me.tearsmilk.systematic.gui.Icons;
import me.tearsmilk.systematic.pebble.Pebble;
import me.tearsmilk.systematic.trade.TradeService.Session;
import me.tearsmilk.systematic.util.Numbers;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * The window of a trade: the own things on the left, those of the other one on the right. It only shows pictures of what
 * the journal says, nobody ever takes something out of it by hand.
 */
final class TradeWindow {

    /** For each of them. */
    static final int PLACES = 20;
    private static final int SIZE = 54;
    private static final int[] FRAME = {4, 13, 22, 31, 40, 45, 46, 47, 48, 49, 50, 51, 52, 53};
    private static final long TYPING = 30_000;
    private final SystematicPlugin plugin;
    private final TradeService service;

    TradeWindow(SystematicPlugin plugin, TradeService service) {
        this.plugin = plugin;
        this.service = service;
    }

    private static int slot(int place, boolean mine) {
        return place / 4 * 9 + place % 4 + (mine ? 0 : 5);
    }

    void open(Session s) {
        for (int side = 0; side < 2; side++) {
            Player p = s.players[side];
            s.windows[side] = Bukkit.createInventory(null, SIZE, plugin.icons().title(p, "trade", "player", s.other(p).getName()));
        }
        draw(s);
        for (int side = 0; side < 2; side++) {
            show(s, side);
        }
    }

    private void show(Session s, int side) {
        if (service.session(s.players[side]) != s) {
            return;
        }
        s.players[side].openInventory(s.windows[side]);
        if (!s.players[side].getOpenInventory().getTopInventory().equals(s.windows[side])) { // another plugin does not let him
            service.cancel(s, "trade.cancelled");
        }
    }

    /** Both see the same at once. */
    void draw(Session s) {
        long now = System.currentTimeMillis();
        s.shown = s.deal.seconds(now);
        s.changed = s.deal.justChanged(0, now) || s.deal.justChanged(1, now);
        for (int side = 0; side < 2; side++) {
            if (s.windows[side] == null) {
                continue;
            }
            ItemStack[] next = draw(s, side, now);
            for (int i = 0; i < SIZE; i++) { // only what is different is sent to the player
                ItemStack before = s.windows[side].getItem(i);
                if (next[i] == null ? before != null : !next[i].equals(before)) {
                    s.windows[side].setItem(i, next[i]);
                }
            }
        }
    }

    private ItemStack[] draw(Session s, int side, long now) {
        Player p = s.players[side];
        Player other = s.players[1 - side];
        ItemStack[] out = new ItemStack[SIZE];
        Icons icons = plugin.icons();
        for (int slot : FRAME) {
            out[slot] = icons.pane(p, slot < 45 ? "corner" : "filler");
        }
        things(s, side, true, out);
        things(s, 1 - side, false, out);
        double tax = service.tax();
        long mine = s.deal.coins(side);
        long his = s.deal.coins(1 - side);
        long[] steps = steps();
        put(out, p, "coins", 45, Material.GOLD_INGOT, 1, "price", plugin.money(mine), "small", plugin.money(steps[0]), "big", plugin.money(steps[1]),
                "tax", tax <= 0 || mine == 0 ? "" : icons.line("gui.trade.tax", "tax", TradeService.percent(tax), "price", plugin.money(Deal.after(mine, tax)), "player", other.getName()));
        put(out, p, "his-coins", 53, Material.GOLD_INGOT, 1, "player", other.getName(), "price", plugin.money(his),
                "tax", tax <= 0 || his == 0 ? "" : icons.line("gui.trade.his-tax", "tax", TradeService.percent(tax), "price", plugin.money(Deal.after(his, tax))));
        String time = s.shown == 0 ? "" : icons.line("gui.trade.countdown", "time", String.valueOf(s.shown));
        ready(out, p, s.deal.ready(side), "ready", 47, s, time, s.deal.justChanged(1 - side, now) ? icons.line("gui.trade.changed") : "", other);
        ready(out, p, s.deal.ready(1 - side), "his-ready", 51, s, time, "", other);
        put(out, p, "info", 49, Material.WRITABLE_BOOK, 1, "player", other.getName());
        return out;
    }

    private void ready(ItemStack[] out, Player p, boolean yes, String name, int slot, Session s, String time, String changed, Player other) {
        put(out, p, name + (yes ? "-yes" : "-no"), slot, yes ? Material.LIME_CONCRETE : Material.RED_CONCRETE, Math.max(1, s.shown), "time", time, "changed", changed, "player", other.getName());
    }

    private void put(ItemStack[] out, Player p, String name, int slot, Material item, int amount, String... values) {
        int at = plugin.icons().slot("trade", name, slot);
        if (at >= 0 && at < SIZE) {
            out[at] = plugin.icons().button(p, "trade", name, item, values).asQuantity(Math.min(64, amount));
        }
    }

    /** Pebbles only as pictures: real ones do not lie in a menu. */
    private void things(Session s, int side, boolean mine, ItemStack[] out) {
        List<TradeBook.Entry> all = service.book().offer(s.id, s.players[side].getUniqueId());
        for (int i = 0; i < PLACES; i++) {
            TradeBook.Entry e = i < all.size() ? all.get(i) : null;
            if (mine) {
                s.places[side][i] = e == null ? 0 : e.id();
            }
            if (e != null) {
                ItemStack item = service.read(e);
                out[slot(i, mine)] = Pebble.is(item) ? plugin.pebbles().icon(e.n()) : item;
            }
        }
    }

    private long[] steps() {
        List<Long> all = service.settings().getLongList("coin-steps");
        return new long[] {all.isEmpty() ? 1000 : Math.max(1, all.get(0)), all.size() < 2 ? 10_000 : Math.max(1, all.get(1))};
    }

    /**
     * After the event of the click.
     *
     * @param raw  the place in the view: first the window, then his inventory
     * @param slot the same place in the inventory it belongs to
     * @param item what he saw there
     */
    void click(Session s, Player p, int raw, int slot, ClickType type, ItemStack item) {
        boolean one = type == ClickType.RIGHT || type == ClickType.SHIFT_RIGHT;
        boolean all = type == ClickType.LEFT || type == ClickType.SHIFT_LEFT;
        int side = s.side(p);
        if (raw >= SIZE) {
            if ((one || all) && item != null && slot < 36) {
                service.put(s, p, slot, item, one);
            }
            return;
        }
        Icons icons = plugin.icons();
        if (raw == icons.slot("trade", "coins", 45)) {
            long step = steps()[type.isShiftClick() ? 1 : 0];
            if (one || all) {
                service.coins(s, p, s.deal.coins(side) + (all ? step : -step));
            } else if (type == ClickType.DROP || type == ClickType.CONTROL_DROP || type == ClickType.MIDDLE) {
                ask(s, p);
            }
        } else if (raw == icons.slot("trade", s.deal.ready(side) ? "ready-yes" : "ready-no", 47)) {
            if (one || all) {
                service.ready(s, p);
            }
        } else if (raw % 9 < 4 && raw < 45 && (one || all)) {
            long entry = s.places[side][raw / 9 * 4 + raw % 9];
            if (entry != 0) {
                service.get(s, p, entry, one);
            }
        }
    }

    // ---------------------------------------------------------------- a sum in the chat

    private void ask(Session s, Player p) {
        s.typing[s.side(p)] = System.currentTimeMillis() + TYPING; // closing the window does not end the trade now
        p.closeInventory();
        plugin.messages().send(p, "trade.type");
    }

    void typed(Session s, Player p, String text) {
        int side = s.side(p);
        if (s.typing[side] == 0) {
            return;
        }
        boolean stop = text.equalsIgnoreCase("cancel") || text.equalsIgnoreCase("отмена");
        long cents = stop ? 0 : Numbers.cents(text);
        if (!stop && (cents < 0 || cents % 100 != 0)) {
            plugin.messages().send(p, "trade.number");
        } else if (!stop) {
            service.coins(s, p, cents / 100);
        }
        back(s, side);
    }

    /** He sees the window again. */
    void back(Session s, int side) {
        s.typing[side] = 0;
        show(s, side);
    }
}
