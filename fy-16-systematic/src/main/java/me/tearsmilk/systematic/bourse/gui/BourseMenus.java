package me.tearsmilk.systematic.bourse.gui;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.bourse.Bourse;
import me.tearsmilk.systematic.exchange.BourseBook;
import me.tearsmilk.systematic.gui.Icons;
import me.tearsmilk.systematic.gui.Menu;
import me.tearsmilk.systematic.pebble.Pebble;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * The menus of the credits exchange: "Биржа" with the orders, "Продажа кредитов" to sell into one of them, "Покупка
 * кредитов" to make an order of his own. They only show and ask: every change is done and checked by {@link Bourse}.
 */
public final class BourseMenus {

    static final String MAIN = "bourse";
    static final String SELL = "bourse-sell";
    static final String BUY = "bourse-buy";
    static final String MINE = "bourse-mine";
    /** Rows 0 to 4 of "Мои заявки". */
    static final int MINE_PLACES = 45;
    /** The credit, as the owner wants it to look. menus.yml bourse.credit.item can name another head. */
    static final String CREDIT = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzQzOGUwYzhkYzU0N2Y0N2E1YWI3MTI0MGNhZDhhNzlmMTVkYjc1NDM3NzNkNzE3NTg4MmVmZDMzZmMyMTY0ZCJ9fX0=";
    /** Rows 0 to 3: the orders. */
    static final int ORDERS = 36;
    /** The amount windows: the buttons from the left, the credit in the middle. */
    static final int[] STEP_SLOTS = {9, 10, 11, 12, 14, 15, 16, 17};
    static final int CENTER = 13;
    static final int HELP = 18;

    private final SystematicPlugin plugin;

    public BourseMenus(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    private Bourse bourse() {
        return plugin.bourse();
    }

    private Icons icons() {
        return plugin.icons();
    }

    // ---------------------------------------------------------------- looks

    private ItemStack credit(Player p, String menu, String button, long amount, String... values) {
        ItemStack head = Pebble.head(CREDIT);
        head.setAmount(Steps.stack(amount));
        return icons().item(head, p, menu, button, values);
    }

    private ItemStack glass(Player p, String menu) {
        return icons().button(p, menu, "glass", Material.RED_STAINED_GLASS_PANE);
    }

    private void glass(Menu m, Player p, String menu, int... slots) {
        ItemStack g = glass(p, menu);
        for (int s : slots) {
            m.put(s, g, null);
        }
    }

    private String coins(long n) {
        return plugin.money(n);
    }

    /** "11 ч 59 мин" from the texts. */
    String left(long millis) {
        long[] t = Steps.left(millis);
        return icons().line("gui.bourse.time", "hours", String.valueOf(t[0]), "minutes", String.valueOf(t[1]));
    }

    /** Why it cannot be done, as one line; "" when it can. */
    String why(Bourse.Result r, String... values) {
        return r == Bourse.Result.OK ? "" : icons().line("gui.bourse.why." + r.name().toLowerCase(Locale.ROOT).replace('_', '-'), values);
    }

    // ---------------------------------------------------------------- Биржа

    /** /exchange */
    public void open(Player p) {
        new Board(p).show();
    }

    private final class Board {
        private final Player p;
        private int page;

        Board(Player p) {
            this.p = p;
        }

        void show() {
            plugin.menuListener().open(p, new Menu(icons().title(p, MAIN), 6, true, this::draw));
        }

        private void draw(Menu m) {
            Bourse b = bourse();
            List<BourseBook.Order> all = b.orders();
            int pages = Steps.pages(all.size(), ORDERS);
            page = Steps.page(page, pages);
            for (int i = 0; i < ORDERS && page * ORDERS + i < all.size(); i++) {
                BourseBook.Order o = all.get(page * ORDERS + i);
                boolean own = o.owner().equals(p.getUniqueId());
                String actions = own ? icons().line("gui.bourse.order.own") : icons().line("gui.bourse.order.actions");
                long id = o.id();
                m.put(i, credit(p, MAIN, "order", o.left(), values(o, "actions", actions)), own ? null : (pl, t) -> {
                    if (bourse().order(id) == null) { // sold out or ended just now
                        plugin.messages().send(pl, "gui.bourse.why.no-order");
                        plugin.sound(pl, "refused");
                        return;
                    }
                    plugin.sound(pl, "request");
                    new Amount(pl, false, id, t.isLeftClick() ? Integer.MAX_VALUE : 0).show();
                });
            }
            glass(m, p, MAIN, 36, 37, 38, 39, 41, 42, 43, 44, 46, 47, 51, 52, 53);

            List<BourseBook.Order> mine = b.myOrders(p.getUniqueId());
            m.put(icons().slot(MAIN, "create", 40), icons().button(p, MAIN, "create", Material.SUNFLOWER, "rate", coins(b.nextRate()), "coins", coins(b.coins(p)),
                    "state", icons().line("gui.bourse.create.click")), (pl, t) -> {
                        plugin.sound(pl, "request");
                        new Amount(pl, true, 0, 0).show();
                    });
            if (mine.isEmpty()) {
                m.put(icons().slot(MAIN, "mine", 45), icons().button(p, MAIN, "mine-none", Material.ENDER_CHEST), null);
            } else {
                long waiting = mine.stream().mapToLong(BourseBook.Order::coins).sum();
                m.put(icons().slot(MAIN, "mine", 45), icons().button(p, MAIN, "mine", Material.ENDER_CHEST, "n", String.valueOf(mine.size()), "coins", coins(waiting)), (pl, t) -> {
                    plugin.sound(pl, "request");
                    new Mine(pl).show();
                });
            }

            m.put(icons().slot(MAIN, "previous", 48), page > 0 ? icons().button(p, MAIN, "previous", Material.ARROW) : glass(p, MAIN), page > 0 ? (pl, t) -> page-- : null);
            boolean more = page + 1 < pages;
            m.put(icons().slot(MAIN, "next", 50), more ? icons().button(p, MAIN, "next", Material.ARROW) : glass(p, MAIN), more ? (pl, t) -> page++ : null);
            long credits = b.credits(p.getUniqueId());
            m.put(icons().slot(MAIN, "balance", 49), credit(p, MAIN, "balance", credits, "credits", String.valueOf(credits), "coins", coins(b.coins(p))),
                    (pl, t) -> plugin.sound(pl, "done")); // the click draws it anew
        }
    }

    /** The words of an order in the texts. */
    private String[] values(BourseBook.Order o, String... more) {
        String[] base = {"player", o.name(), "rate", coins(o.rate()), "left", String.valueOf(o.left()), "wanted", String.valueOf(o.wanted()), "coins", coins(o.coins())};
        String[] all = java.util.Arrays.copyOf(base, base.length + more.length);
        System.arraycopy(more, 0, all, base.length, more.length);
        return all;
    }

    // ---------------------------------------------------------------- Продажа кредитов / Покупка кредитов

    /** "Мои заявки": his orders, newest first; a click asks, a second click a moment later cancels that one. */
    private final class Mine {
        private final Player p;
        private final TwoClicks sure = new TwoClicks();
        private int page;

        Mine(Player p) {
            this.p = p;
        }

        void show() {
            plugin.menuListener().open(p, new Menu(icons().title(p, MINE), 6, true, this::draw));
        }

        private void draw(Menu m) {
            Bourse b = bourse();
            List<BourseBook.Order> all = b.myOrders(p.getUniqueId());
            int pages = Steps.pages(all.size(), MINE_PLACES);
            page = Steps.page(page, pages);
            long now = System.currentTimeMillis();
            for (int i = 0; i < MINE_PLACES && page * MINE_PLACES + i < all.size(); i++) {
                BourseBook.Order o = all.get(page * MINE_PLACES + i);
                long id = o.id();
                boolean asking = sure.asking(now, id); // as it is drawn: the click answers what he saw
                m.put(i, credit(p, MINE, "order", o.left(), values(o, "time", left(b.expires(o) - now), "state",
                        icons().line(asking ? "gui.bourse-mine.order.sure" : "gui.bourse-mine.order.cancel"))), (pl, t) -> {
                            if (sure.click(System.currentTimeMillis(), id, asking)) {
                                bourse().cancel(pl, id);
                            } else {
                                plugin.sound(pl, "request");
                            }
                        });
            }
            if (all.isEmpty()) {
                m.put(22, icons().button(p, MINE, "none", Material.BARRIER), null);
            }
            glass(m, p, MINE, 46, 47, 49, 51, 52, 53);
            m.put(icons().slot(MINE, "back", 45), icons().button(p, MINE, "back", Material.ARROW), (pl, t) -> {
                plugin.sound(pl, "request");
                open(pl);
            });
            m.put(icons().slot(MINE, "previous", 48), page > 0 ? icons().button(p, MINE, "previous", Material.ARROW) : glass(p, MINE), page > 0 ? (pl, t) -> page-- : null);
            boolean more = page + 1 < pages;
            m.put(icons().slot(MINE, "next", 50), more ? icons().button(p, MINE, "next", Material.ARROW) : glass(p, MINE), more ? (pl, t) -> page++ : null);
        }
    }

    /** The window with -50 ... +50: selling into an order, or making an order. */
    private final class Amount {
        private final Player p;
        private final boolean buy;
        private final long order;
        /** What he has chosen. Only his own clicks change it: a redraw every second must not change what a click does. */
        private int n;
        /** The rate he has seen and confirms (making an order); likewise only his own clicks change it. */
        private long rate;
        private boolean fresh = true;
        /** An action is on its way or done: a second click queued in the same moment does nothing. */
        private boolean done;
        private String title;

        /** @param n at the start: 0 = the least, Integer.MAX_VALUE = all */
        Amount(Player p, boolean buy, long order, int n) {
            this.p = p;
            this.buy = buy;
            this.order = order;
            this.n = n;
        }

        void show() {
            title = icons().title(p, buy ? BUY : SELL);
            plugin.menuListener().open(p, new Menu(title, 3, true, this::draw));
        }

        /** To the board, unless he has closed this window meanwhile. */
        private void back() {
            done = true;
            plugin.sched().entity(p, () -> {
                if (p.getOpenInventory().getTopInventory().getSize() == 27 && title.equals(p.getOpenInventory().getTitle())) {
                    open(p);
                }
            });
        }

        /** What a click on the credit does, decided when it was drawn. */
        private void act(Player pl, boolean stale, int count, long seen, int fresher, long fresherRate) {
            if (done) {
                return;
            }
            if (stale) { // what he sees is old: the click shows the new numbers first, nothing is sold or bought
                n = fresher;
                rate = fresherRate;
                plugin.sound(pl, "refused");
                return;
            }
            done = true;
            Bourse.Result r = buy ? bourse().create(pl, count, seen) : bourse().fill(pl, order, count);
            if (r == Bourse.Result.OK || r == Bourse.Result.NO_ORDER || r == Bourse.Result.PENDING) { // PENDING: his order comes by itself
                back();
            } else {
                done = false; // the window stays; the redraw after the click shows the reason
                if (r == Bourse.Result.RATE_CHANGED || r == Bourse.Result.ORDER_CHANGED) {
                    rate = 0;
                    fresh = true;
                }
            }
        }

        private void draw(Menu m) {
            if (done) {
                return;
            }
            String menu = buy ? BUY : SELL;
            Bourse b = bourse();
            // the rows above and below stay empty: glass there runs together with the ± buttons
            int least;
            int most;
            int shown;
            long shownRate;
            boolean stale;
            Bourse.Result result;
            String[] values;
            long credits = b.credits(p.getUniqueId());
            if (buy) {
                Bourse.CreatePreview v = b.previewCreate(p, n);
                if (fresh) {
                    n = v.n();
                    rate = v.rate();
                    fresh = false;
                }
                least = b.min();
                most = v.max();
                shown = n;
                shownRate = rate;
                stale = v.n() != n || v.rate() != rate;
                result = v.result();
                long cost = Steps.coins(n, rate);
                values = new String[] {"n", String.valueOf(n), "cost", coins(Math.max(0, cost)), "rate", coins(rate), "min", String.valueOf(least)};
                fill(m, menu, values, stale, result, shown, shownRate, v.n(), v.rate());
            } else {
                Bourse.FillPreview v = b.previewFill(p, order, n);
                if (v.order() == null) {
                    plugin.messages().send(p, "gui.bourse.why.no-order");
                    back(); // sold out or gone meanwhile; the board shows what there is now
                    return;
                }
                if (fresh) {
                    n = v.n();
                    fresh = false;
                }
                least = v.min();
                most = v.max();
                shown = n;
                shownRate = v.order().rate(); // an order keeps its rate
                stale = v.n() != n;
                result = v.result();
                long receive = Steps.coins(n, shownRate);
                values = new String[] {"player", v.order().name(), "n", String.valueOf(n), "receive", coins(Math.max(0, receive)), "rate", coins(shownRate), "min",
                        String.valueOf(least), "left", String.valueOf(v.order().left())};
                fill(m, menu, values, stale, result, shown, shownRate, v.n(), shownRate);
            }
            for (int i = 0; i < Steps.BUTTONS.length; i++) {
                int by = Steps.BUTTONS[i];
                String button = by < 0 ? "minus" : "plus";
                m.put(STEP_SLOTS[i], icons().button(p, menu, button, by < 0 ? Material.RED_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE, "by", Steps.label(by), "count",
                        String.valueOf(Math.abs(by))), (pl, t) -> {
                            int before = n;
                            n = (int) Steps.change(n, by, least, most);
                            if (buy) {
                                rate = bourse().nextRate(); // he acts and sees the window again before he can confirm
                            }
                            plugin.sound(pl, n == before ? "refused" : "request");
                        });
            }
            m.put(HELP, icons().button(p, menu, "help", Material.WRITABLE_BOOK, "credits", String.valueOf(credits), "coins", coins(b.coins(p)), "min", String.valueOf(b.min()),
                    "hours", b.rules().hoursText()), null);
        }

        private void fill(Menu m, String menu, String[] values, boolean stale, Bourse.Result result, int count, long seen, int fresher, long fresherRate) {
            String state = stale ? icons().line("gui.bourse.changed") : result == Bourse.Result.OK ? icons().line("gui." + menu + ".order.click") : why(result, values);
            m.put(CENTER, credit(p, menu, "order", count, with(values, "state", state)), stale || result == Bourse.Result.OK ? (pl, t) -> act(pl, stale, count, seen, fresher, fresherRate) : null);
        }
    }

    private static String[] with(String[] values, String... more) {
        String[] all = java.util.Arrays.copyOf(values, values.length + more.length);
        System.arraycopy(more, 0, all, values.length, more.length);
        return all;
    }
}
