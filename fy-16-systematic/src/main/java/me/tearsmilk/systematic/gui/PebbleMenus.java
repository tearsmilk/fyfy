package me.tearsmilk.systematic.gui;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.chest.ChestBook;
import me.tearsmilk.systematic.exchange.Exchange;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.money.Bank;
import me.tearsmilk.systematic.util.Numbers;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongConsumer;

/** /kameshki: what pebbles are, and the orders of the players. */
public final class PebbleMenus {

    /** Places for orders. */
    private static final int PAGE = 21;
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

    /** The most that somebody else pays. */
    private long best(UUID seller) {
        return ledger().orders().stream().filter(o -> !o.buyer().equals(seller)).mapToLong(Ledger.Order::unit).max().orElse(0);
    }

    /** Accents of the frame of the help: the middle of both sides and of the bottom. */
    private static final int[] ACCENTS = {18, 26, 39, 40, 41};
    private static final int[] CORNERS = {0, 8, 36};
    private static final int[] FRAME = {1, 2, 6, 7, 9, 17, 27, 35, 37, 38, 42, 43};

    /** What pebbles are, one icon for each question. */
    public void main(Player viewer) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "main"), 5, true, m -> {
            icons().fill(m, viewer, "filler", FRAME);
            icons().fill(m, viewer, "corner", CORNERS);
            icons().fill(m, viewer, "accent", ACCENTS);
            UUID id = viewer.getUniqueId();
            var settings = plugin.pebbles().settings();
            button(m, viewer, "main", "what", 4, Material.PLAYER_HEAD, null, "has", String.valueOf(plugin.pebbles().count(viewer)), "stored", String.valueOf(stored(id)), "place", place(id));
            button(m, viewer, "main", "chest", 13, Material.OXIDIZED_COPPER_CHEST, (p, t) -> craft(p), "count", String.valueOf(settings.getInt("chest.per-region", 8)));
            button(m, viewer, "main", "grief", 19, Material.TNT, null);
            button(m, viewer, "main", "value", 21, Material.MUSIC_DISC_5, null);
            button(m, viewer, "main", "find", 23, Material.CHEST, null);
            button(m, viewer, "main", "amethysts", 25, Material.AMETHYST_SHARD, null);
            button(m, viewer, "main", "earn", 31, Material.GOLD_INGOT, (p, t) -> market(p, 0, false), "price", price(best(id)), "min", plugin.cents(exchange().least()));
            button(m, viewer, "main", "close", 44, Material.ARROW, (p, t) -> p.closeInventory());
        }));
    }

    /** In all his special chests. */
    private int stored(UUID id) {
        return plugin.pebbles().chests().top().stream().filter(x -> x.owner().equals(id)).mapToInt(ChestBook.Place::count).sum();
    }

    private String place(UUID id) {
        List<ChestBook.Place> top = plugin.pebbles().chests().top();
        for (int i = 0; i < top.size(); i++) {
            if (top.get(i).owner().equals(id)) {
                return String.valueOf(i + 1);
            }
        }
        return "-";
    }

    /** How the special chest is made. */
    private void craft(Player viewer) {
        plugin.menuListener().open(viewer, Menu.table(icons().title(viewer, "craft"), m -> {
            m.put(0, plugin.pebbles().chest().icon(), null);
            for (int slot : new int[] {2, 4, 6, 8}) {
                m.put(slot, plugin.pebbles().icon(1), null);
            }
            m.put(5, new ItemStack(Material.CHEST), null);
            m.put(9, icons().button(viewer, "common", "back", Material.ARROW), (p, t) -> main(p));
        }));
    }

    /** The orders, who pays most first. @param mine only his own */
    public void market(Player viewer, int page, boolean mine) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, mine ? "mine" : "market"), 6, true, m -> {
            frame(m, viewer);
            UUID id = viewer.getUniqueId();
            List<Ledger.Order> all = ledger().orders();
            if (mine) {
                all.removeIf(o -> !o.buyer().equals(id));
            }
            long now = System.currentTimeMillis();
            List<String> sales = new ArrayList<>();
            ledger().lastSales(5).forEach(x -> sales.add(icons().line("gui.market.sale", "count", String.valueOf(x.n()), "price", plugin.cents(x.unit()), "time", span(now - x.time()))));
            button(m, viewer, "market", "info", 4, Material.IRON_NUGGET, null, "best", price(best(id)), "avg", price(ledger().average(now)), "today", String.valueOf(ledger().soldToday(now)),
                    "has", String.valueOf(plugin.pebbles().count(viewer)), "sales", sales.isEmpty() ? icons().line("gui.market.no-sales") : String.join("\n", sales));
            double days = plugin.pebbles().settings().getDouble("expire-days", 7);
            for (int i = 0; i < PAGE && page * PAGE + i < all.size(); i++) {
                Ledger.Order o = all.get(page * PAGE + i);
                boolean own = o.buyer().equals(id);
                m.put(10 + i / 7 * 9 + i % 7, icons().button(viewer, "market", own ? "own" : "order", Material.IRON_NUGGET, "count", String.valueOf(o.left()), "unit", plugin.cents(o.unit()),
                        "price", plugin.cents(o.left() * o.unit()), "player", ledger().name(o.buyer()), "time", days <= 0 ? "-" : span(o.time() + Math.round(days * 86_400_000L) - now)), (p, t) -> {
                            if (!own) {
                                sell(p, o.id(), Math.min(o.left(), Math.max(1, plugin.pebbles().count(p))));
                            } else if (t.isRightClick()) {
                                exchange().cancel(p, o.id());
                            }
                        });
            }
            if (all.isEmpty()) {
                m.put(22, icons().button(viewer, "market", "empty", Material.LIGHT_GRAY_DYE), null);
            }
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> {
                if (mine) {
                    market(p, 0, false);
                } else {
                    main(p);
                }
            });
            button(m, viewer, "market", "create", 49, Material.WRITABLE_BOOK, (p, t) -> order(p, 1, exchange().usual()), "min", plugin.cents(exchange().least()));
            if (!mine) {
                button(m, viewer, "market", "mine", 51, Material.CHEST_MINECART, (p, t) -> market(p, 0, true), "count", String.valueOf(all.stream().filter(o -> o.buyer().equals(id)).count()));
            }
            if (page > 0) {
                button(m, viewer, "common", "previous", 48, Material.ARROW, (p, t) -> market(p, page - 1, mine));
            }
            if ((page + 1) * PAGE < all.size()) {
                button(m, viewer, "common", "next", 50, Material.ARROW, (p, t) -> market(p, page + 1, mine));
            }
        }));
    }

    /** "2 д", "5 ч", "3 мин". */
    private String span(long millis) {
        String[] units = plugin.messages().raw("time.units", "d h min").split(" ");
        long min = Math.max(0, millis / 60_000);
        return min >= 1440 ? min / 1440 + " " + units[0] : min >= 60 ? min / 60 + " " + units[1] : min + " " + units[2];
    }

    /**
     * A number with three buttons on each side; a click on the number itself asks in the chat.
     *
     * @param money the number is a sum in hundredths, the steps are whole coins
     */
    private void steps(Menu m, Player viewer, int middle, boolean money, int[] steps, long now, LongConsumer to, String... values) {
        for (int i = -3; i <= 3; i++) {
            if (i != 0) {
                int step = steps[Math.abs(i) - 1] * Integer.signum(i);
                String shown = (step < 0 ? "-" : "+") + (money ? plugin.money(Math.abs(step)) : String.valueOf(Math.abs(step)));
                m.put(middle + i, icons().button(viewer, "number", step < 0 ? "less" : "more", step < 0 ? Material.RED_DYE : Material.LIME_DYE, "step", shown), (p, t) -> to.accept(now + (money ? step * 100L : step)));
            }
        }
        String name = money ? "price" : "amount";
        List<String> words = new ArrayList<>(List.of("count", money ? plugin.cents(now) : String.valueOf(now)));
        words.addAll(List.of(values));
        m.put(middle, icons().button(viewer, "number", name, Material.NAME_TAG, words.toArray(new String[0])), (p, t) -> plugin.menuListener().ask(p, "ask." + name, text -> {
            long said = money ? Numbers.cents(text) : Numbers.count(text);
            if (said < 0) {
                plugin.messages().send(p, "ask.number");
            }
            to.accept(said < 0 ? now : said);
        }));
    }

    /** A new order: how many, and what he pays for one. */
    public void order(Player viewer, int count, long wish) {
        int n = Math.max(1, Math.min(exchange().largest(), count));
        // a price that is not allowed is refused with a word, and the nearest one stands there
        long unit = exchange().price(viewer, wish) ? wish : Math.max(exchange().least(), Math.min(exchange().most(), wish / 100 * 100));
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "order"), 6, false, m -> {
            frame(m, viewer);
            steps(m, viewer, 13, false, new int[] {1, 8, 64}, n, to -> order(viewer, (int) Math.min(Integer.MAX_VALUE, to), unit));
            steps(m, viewer, 22, true, new int[] {1000, 10_000, 100_000}, unit, to -> order(viewer, n, to), "min", plugin.cents(exchange().least()), "max", plugin.cents(exchange().most()));
            Bank bank = plugin.bank("");
            double balance = bank == null ? Double.NaN : bank.balance(viewer.getUniqueId());
            boolean can = balance >= n * unit / 100D;
            button(m, viewer, "order", can ? "confirm" : "confirm-no", 40, can ? Material.IRON_BLOCK : Material.LIGHT_GRAY_DYE, !can ? null : (p, t) -> {
                if (exchange().order(p, n, unit)) {
                    market(p, 0, false);
                }
            }, "count", String.valueOf(n), "unit", plugin.cents(unit), "price", plugin.cents(n * unit), "best", price(best(viewer.getUniqueId())),
                    "avg", price(ledger().average(System.currentTimeMillis())), "balance", Double.isNaN(balance) ? "-" : plugin.money(balance));
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> market(p, 0, false));
        }));
    }

    /** Pebbles for an order of somebody else. */
    public void sell(Player viewer, long id, int count) {
        Ledger.Order o = ledger().order(id);
        if (o == null) {
            plugin.messages().send(viewer, "exchange.gone");
            market(viewer, 0, false);
            return;
        }
        int has = plugin.pebbles().count(viewer);
        int most = Math.min(has, o.left());
        int n = Math.max(1, Math.min(Math.max(1, most), count));
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "sell"), 6, false, m -> {
            frame(m, viewer);
            steps(m, viewer, 13, false, new int[] {1, 8, 64}, n, to -> sell(viewer, id, (int) Math.min(Integer.MAX_VALUE, to)));
            boolean can = has >= n;
            button(m, viewer, "sell", can ? "confirm" : "confirm-no", 31, can ? Material.IRON_BLOCK : Material.LIGHT_GRAY_DYE, !can ? null : (p, t) -> {
                exchange().sell(p, id, n, o.unit());
                market(p, 0, false);
            }, "count", String.valueOf(n), "unit", plugin.cents(o.unit()), "price", plugin.cents(n * o.unit()), "player", ledger().name(o.buyer()), "left", String.valueOf(o.left()), "has", String.valueOf(has));
            button(m, viewer, "common", "back", 45, Material.ARROW, (p, t) -> market(p, 0, false));
        }));
    }
}
