package me.tearsmilk.systematic.gui;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.exchange.Exchange;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.money.Bank;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

/** /kameshki: what pebbles are, and the market of the players. */
public final class PebbleMenus {

    /** Places for offers. */
    private static final int PAGE = 21;
    private static final int MOST = 2304;
    private final SystematicPlugin plugin;

    public PebbleMenus(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    private Icons icons() {
        return plugin.icons();
    }

    private Exchange exchange() {
        return plugin.pebbles().exchange();
    }

    private Ledger ledger() {
        return exchange().ledger();
    }

    private void frame(Menu m, Player p) {
        int size = m.size();
        for (int i = 0; i < size; i++) {
            if (i < 9 || i >= size - 9 || i % 9 == 0 || i % 9 == 8) {
                boolean corner = i == 0 || i == 8 || i == size - 9 || i == size - 1;
                icons().fill(m, p, corner ? "corner" : "filler", i);
            }
        }
    }

    private void button(Menu m, Player p, String menu, String name, int slot, Material item, Menu.Click click, String... values) {
        m.put(icons().slot(menu, name, slot), icons().button(p, menu, name, item, values), click);
    }

    /** "-" when there is none. */
    private String price(long cents) {
        return cents == 0 ? "-" : plugin.cents(cents);
    }

    public void main(Player viewer) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "main"), 6, true, m -> {
            frame(m, viewer);
            UUID id = viewer.getUniqueId();
            button(m, viewer, "main", "what", 4, Material.IRON_NUGGET, null);
            button(m, viewer, "main", "find", 19, Material.SPYGLASS, null);
            button(m, viewer, "main", "keep", 21, Material.CHEST, null);
            button(m, viewer, "main", "never", 23, Material.BARRIER, null);
            button(m, viewer, "main", "use", 25, Material.SMITHING_TABLE, null);
            button(m, viewer, "main", "exchange", 38, Material.IRON_INGOT, (p, t) -> market(p, 0), "price", price(ledger().lowest()), "count", String.valueOf(ledger().forSale(id)));
            box(m, viewer, "main", 40);
            Ledger.Stats s = ledger().stats(id);
            button(m, viewer, "main", "stats", 42, Material.PAPER, null, "has", String.valueOf(plugin.pebbles().carry().count(viewer)), "found", String.valueOf(s.found()),
                    "sold", String.valueOf(s.sold()), "bought", String.valueOf(s.bought()), "earned", plugin.cents(s.earned()), "spent", plugin.cents(s.spent()));
        }));
    }

    private void box(Menu m, Player viewer, String menu, int slot) {
        int n = ledger().box(viewer.getUniqueId());
        button(m, viewer, menu, n > 0 ? "box" : "box-empty", slot, n > 0 ? Material.HOPPER_MINECART : Material.MINECART, n == 0 ? null : (p, t) -> exchange().empty(p), "count", String.valueOf(n));
    }

    /** All offers, the cheapest first. */
    public void market(Player viewer, int page) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "market"), 6, true, m -> {
            frame(m, viewer);
            UUID id = viewer.getUniqueId();
            List<Ledger.Offer> all = ledger().offers();
            long now = System.currentTimeMillis();
            List<String> sales = new ArrayList<>();
            ledger().lastSales(5).forEach(x -> sales.add(icons().line("gui.market.sale", "count", String.valueOf(x.n()), "price", plugin.cents(x.unit()), "time", ago(now - x.time()))));
            button(m, viewer, "market", "info", 4, Material.IRON_NUGGET, null, "min", price(ledger().lowest()), "avg", price(ledger().average(now)), "today", String.valueOf(ledger().soldToday(now)),
                    "count", String.valueOf(all.stream().mapToInt(Ledger.Offer::left).sum()), "sales", sales.isEmpty() ? plugin.messages().raw("gui.market.no-sales", "-") : String.join("\n", sales));
            for (int i = 0; i < PAGE && page * PAGE + i < all.size(); i++) {
                Ledger.Offer o = all.get(page * PAGE + i);
                boolean own = o.seller().equals(id);
                double days = plugin.pebbles().settings().getDouble("expire-days", 7);
                m.put(10 + i / 7 * 9 + i % 7, icons().button(viewer, "market", own ? "own" : "offer", Material.IRON_NUGGET, "count", String.valueOf(o.left()), "unit", plugin.cents(o.unit()),
                        "price", plugin.cents(o.left() * o.unit()), "player", ledger().name(o.seller()), "time", days <= 0 ? "-" : ago(o.time() + Math.round(days * 86_400_000L) - now)), (p, t) -> {
                            if (!own) {
                                buy(p, o.id(), Math.min(o.left(), 1));
                            } else if (t.isRightClick()) {
                                exchange().cancel(p, o.id());
                            }
                        });
            }
            if (all.isEmpty()) {
                m.put(22, icons().button(viewer, "market", "empty", Material.LIGHT_GRAY_DYE), null);
            }
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> main(p));
            button(m, viewer, "market", "sell", 47, Material.IRON_INGOT, (p, t) -> sell(p, Math.max(1, plugin.pebbles().count(p)), exchange().suggested()), "has", String.valueOf(plugin.pebbles().carry().count(viewer)));
            box(m, viewer, "market", 49);
            button(m, viewer, "market", "buy", 51, Material.IRON_BLOCK, (p, t) -> buy(p, 0, 1), "count", String.valueOf(ledger().forSale(id)), "price", price(ledger().lowest()));
            if (page > 0) {
                button(m, viewer, "common", "previous", 48, Material.ARROW, (p, t) -> market(p, page - 1));
            }
            if ((page + 1) * PAGE < all.size()) {
                button(m, viewer, "common", "next", 50, Material.ARROW, (p, t) -> market(p, page + 1));
            }
        }));
    }

    /** "2 д", "5 ч", "3 мин". */
    private String ago(long millis) {
        String[] units = plugin.messages().raw("time.units", "d h min").split(" ");
        long min = Math.max(0, millis / 60_000);
        return min >= 1440 ? min / 1440 + " " + units[0] : min >= 60 ? min / 60 + " " + units[1] : min + " " + units[2];
    }

    /** A number with buttons around it; a click on the number itself asks in the chat. */
    private void steps(Menu m, Player viewer, int middle, String name, int[] steps, long now, long scale, LongConsumer to) {
        int[] places = {-3, -2, -1, 1, 2, 3};
        for (int i = 0; i < 6; i++) {
            int step = steps[i < 3 ? 2 - i : i - 3] * (i < 3 ? -1 : 1);
            m.put(middle + places[i], icons().button(viewer, "number", step < 0 ? "less" : "more", step < 0 ? Material.RED_DYE : Material.LIME_DYE, "step", (step < 0 ? "-" : "+") + Math.abs(step)),
                    (p, t) -> to.accept(now + step * scale));
        }
        m.put(middle, icons().button(viewer, "number", name, Material.NAME_TAG, "count", scale == 1 ? String.valueOf(now) : plugin.cents(now)), (p, t) -> ask(p, name, scale, now, to));
    }

    private void ask(Player viewer, String name, long scale, long before, LongConsumer to) {
        plugin.menuListener().ask(viewer, "ask." + name, text -> {
            String t = text.replace(',', '.').replace(" ", "");
            boolean good = scale == 1 ? t.matches("\\d{1,6}") : t.matches("\\d{1,12}(\\.\\d{1,2})?");
            if (!good) {
                plugin.messages().send(viewer, "ask.number");
            }
            to.accept(good ? Math.round(Double.parseDouble(t) * scale) : before);
        });
    }

    /** The seller chooses how many and for how much. */
    public void sell(Player viewer, int count, long unit) {
        int has = plugin.pebbles().count(viewer);
        int n = Math.max(1, Math.min(Math.max(1, has), count));
        long price = exchange().price(unit);
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "sell"), 6, false, m -> {
            frame(m, viewer);
            steps(m, viewer, 13, "amount", new int[] {1, 8, 64}, n, 1, to -> sell(viewer, (int) Math.min(MOST, to), price));
            steps(m, viewer, 22, "price", new int[] {1, 10, 100}, price, 100, to -> sell(viewer, n, to));
            long fee = exchange().fee(n, price);
            boolean can = has >= n;
            button(m, viewer, "sell", can ? "confirm" : "confirm-no", 40, can ? Material.IRON_BLOCK : Material.LIGHT_GRAY_DYE, !can ? null : (p, t) -> {
                if (exchange().sell(p, n, price)) {
                    market(p, 0);
                }
            }, "count", String.valueOf(n), "unit", plugin.cents(price), "price", plugin.cents(n * price), "fee", fee == 0 ? "0" : plugin.cents(fee), "min", price(ledger().lowest()),
                    "avg", price(ledger().average(System.currentTimeMillis())), "has", String.valueOf(has));
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> market(p, 0));
        }));
    }

    /** The buyer chooses how many and sees what it costs. @param offer 0 = from the cheapest upwards */
    public void buy(Player viewer, long offer, int count) {
        Ledger.Offer one = offer == 0 ? null : ledger().offer(offer);
        int most = offer == 0 ? ledger().forSale(viewer.getUniqueId()) : one == null ? 0 : one.left();
        if (most == 0) {
            plugin.messages().send(viewer, offer == 0 ? "exchange.nothing" : "exchange.gone");
            market(viewer, 0);
            return;
        }
        int n = Math.max(1, Math.min(most, count));
        List<Ledger.Fill> fills = one == null ? ledger().cheapest(viewer.getUniqueId(), n) : List.of(new Ledger.Fill(offer, n));
        long cost = exchange().cost(fills);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < fills.size() && i < 6; i++) {
            Ledger.Offer o = ledger().offer(fills.get(i).offer());
            parts.add(icons().line("gui.buy.part", "count", String.valueOf(fills.get(i).n()), "unit", plugin.cents(o.unit()), "player", ledger().name(o.seller())));
        }
        if (fills.size() > 6) {
            parts.add(icons().line("gui.buy.more", "count", String.valueOf(fills.size() - 6)));
        }
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "buy"), 6, false, m -> {
            frame(m, viewer);
            IntConsumer to = next -> buy(viewer, offer, next);
            steps(m, viewer, 13, "amount", new int[] {1, 8, 64}, n, 1, next -> to.accept((int) Math.min(MOST, next)));
            Bank bank = plugin.bank("");
            double balance = bank == null ? Double.NaN : bank.balance(viewer.getUniqueId());
            boolean can = balance >= cost / 100D;
            button(m, viewer, "buy", can ? "confirm" : "confirm-no", 40, can ? Material.IRON_BLOCK : Material.LIGHT_GRAY_DYE, !can ? null : (p, t) -> {
                if (exchange().buy(p, fills, cost)) {
                    market(p, 0);
                } else {
                    buy(p, offer, n); // with the new price
                }
            }, "count", String.valueOf(n), "price", plugin.cents(cost), "unit", plugin.cents(Math.round((double) cost / n)), "parts", String.join("\n", parts), "most", String.valueOf(most),
                    "balance", Double.isNaN(balance) ? "-" : plugin.money(balance));
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> market(p, 0));
        }));
    }
}
