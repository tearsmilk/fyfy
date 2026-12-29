package me.tearsmilk.systematic.bourse;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.credits.CreditsService;
import me.tearsmilk.systematic.exchange.BourseBook;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.exchange.Trades;
import me.tearsmilk.systematic.money.Bank;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The credits exchange: players order credits for coins at a rate they do not choose, others sell them credits. The menus
 * are built on top of this; every action here checks everything again and tells the player itself.
 */
public final class Bourse implements Listener {

    /** HAS_ORDER is never returned any more (a player may have many orders); it stays for old callers. */
    public enum Result { OK, TOO_FEW, NOT_ENOUGH_COINS, NOT_ENOUGH_CREDITS, ORDER_CHANGED, HAS_ORDER, OWN_ORDER, NO_ORDER, RATE_CHANGED, NO_ECONOMY, BUSY, PENDING, FAILED }

    /** @param coins his balance, whole coins; @param max the most he can order at this rate */
    public record CreatePreview(int n, long rate, long cost, long coins, int max, Result result) {}

    /** @param receive whole coins he gets; @param credits his credits; @param min, max what he may sell to this order */
    public record FillPreview(BourseBook.Order order, int n, long receive, long credits, int min, int max, Result result) {}

    /** mechanics/exchange.yml. */
    /** @param hours how long an order waits; a fraction is fine, at least 0.01 */
    public record Rules(long base, long step, int min, double hours) {
        static Rules of(ConfigurationSection c) {
            return new Rules(Math.max(1, c == null ? 100_000 : c.getLong("base-rate", 100_000)), Math.max(1, c == null ? 1 : c.getLong("step", 1)),
                    Math.max(1, c == null ? 5 : c.getInt("min", 5)), Math.max(0.01, c == null ? 48 : c.getDouble("hours", 48)));
        }

        /** Milliseconds. */
        public long lifetime() {
            return Math.round(hours * 3_600_000D);
        }

        /** For texts: 48, or 0.5. */
        public String hoursText() {
            return hours == Math.rint(hours) ? String.valueOf((long) hours) : String.valueOf(hours);
        }
    }

    /** What a payment that was open when the server died has become. */
    public enum Settled { PAID, NOT_PAID, UNCLEAR }

    private final SystematicPlugin plugin;
    private final Ledger ledger;
    private final BourseBook book;
    private final Trades money;
    private final CreditsService credits;
    private volatile Rules rules = Rules.of(null);
    /** Payments whose result is known but could not be written yet: written before anything is guessed from a balance. */
    private final java.util.Map<Long, Boolean> known = new java.util.concurrent.ConcurrentHashMap<>();
    private long warned;

    public Bourse(SystematicPlugin plugin, Ledger ledger, Trades money, CreditsService credits) {
        this.plugin = plugin;
        this.ledger = ledger;
        this.book = ledger.bourse();
        this.money = money;
        this.credits = credits;
    }

    public void load(ConfigurationSection settings) {
        rules = Rules.of(settings);
    }

    public Rules rules() {
        return rules;
    }

    // ---------------------------------------------------------------- reading

    public List<BourseBook.Order> orders() {
        return book.orders();
    }

    public BourseBook.Order order(long id) {
        return book.order(id);
    }

    /** His active orders, the newest first. A player may have any number of them. */
    public List<BourseBook.Order> myOrders(UUID player) {
        return book.mineAll(player);
    }

    /** @deprecated a player may have many: {@link #myOrders}. His newest, or null. */
    @Deprecated
    public BourseBook.Order mine(UUID player) {
        return book.mine(player);
    }

    public long expires(BourseBook.Order o) {
        return o.since() + rules.lifetime();
    }

    /**
     * What a new order gets now: the rate of the top order plus the credits that order asked for (times step coins), so
     * the rate grows with the credits that are wanted. Without orders: the base.
     */
    public long nextRate() {
        BourseBook.Order top = book.topOrder();
        return top == null ? rules.base() : top.rate() + Math.max(1, (long) top.wanted() * rules.step());
    }

    public long bestRate() {
        long top = 0;
        for (BourseBook.Order o : book.orders()) {
            top = Math.max(top, o.rate());
        }
        return top == 0 ? rules.base() : top;
    }

    public int min() {
        return rules.min();
    }

    public long credits(UUID player) {
        return ledger.credits(player);
    }

    /** His coins, whole; 0 without an economy. */
    public long coins(Player p) {
        Bank bank = plugin.bank("");
        double has = bank == null ? Double.NaN : bank.balance(p.getUniqueId());
        return Double.isNaN(has) ? 0 : (long) Math.floor(has + 1e-9);
    }

    // ---------------------------------------------------------------- previews

    public CreatePreview previewCreate(Player p, int n) {
        long rate = nextRate();
        long coins = coins(p);
        long most = coins / rate;
        int max = (int) Math.min(Integer.MAX_VALUE, most);
        int min = rules.min();
        int at = Math.max(min, Math.min(n, Math.max(min, max)));
        Result r;
        UUID id = p.getUniqueId();
        if (plugin.bank("") == null) {
            r = Result.NO_ECONOMY;
        } else if (book.busy(id)) {
            r = Result.BUSY;
        } else if (max < min) {
            r = Result.NOT_ENOUGH_COINS;
        } else {
            r = Result.OK;
        }
        return new CreatePreview(at, rate, at * rate, coins, max, r);
    }

    public FillPreview previewFill(Player p, long orderId, int n) {
        BourseBook.Order o = book.order(orderId);
        long has = ledger.credits(p.getUniqueId());
        if (o == null) {
            return new FillPreview(null, 0, 0, has, rules.min(), 0, Result.NO_ORDER);
        }
        int min = Math.min(rules.min(), o.left());
        int max = (int) Math.min(has, o.left());
        int at = Math.max(min, Math.min(n, Math.max(min, max)));
        Result r = o.owner().equals(p.getUniqueId()) ? Result.OWN_ORDER : max < min ? Result.NOT_ENOUGH_CREDITS : Result.OK;
        return new FillPreview(o, at, at * o.rate(), has, min, max, r);
    }

    // ---------------------------------------------------------------- actions

    private void say(Player p, String path, String... values) {
        plugin.messages().send(p, path, values);
    }

    private String n(long n) {
        return String.valueOf(n);
    }

    private Result refuse(Player p, Result r, String... values) {
        say(p, "bourse.result." + r.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'), values);
        plugin.sound(p, "refused");
        return r;
    }

    /** @param rate the one he saw: when another order came first he has to look again */
    public Result create(Player p, int n, long rate) {
        recover(); // what cannot be settled now stays open and blocks only its own player
        CreatePreview v = previewCreate(p, n);
        if (v.result() != Result.OK) {
            return refuse(p, v.result(), "min", n(rules.min()), "rate", plugin.money(v.rate()));
        }
        if (n < rules.min()) {
            return refuse(p, Result.TOO_FEW, "min", n(rules.min()));
        }
        if (rate != v.rate()) {
            return refuse(p, Result.RATE_CHANGED, "rate", plugin.money(v.rate()));
        }
        if (n > v.max()) {
            return refuse(p, Result.NOT_ENOUGH_COINS, "min", n(rules.min()), "rate", plugin.money(v.rate()));
        }
        Bank bank = plugin.bank("");
        UUID id = p.getUniqueId();
        double before = bank.balance(id);
        long cost = n * rate;
        if (Double.isNaN(before) || before + 1e-9 < cost) {
            return refuse(p, Result.NOT_ENOUGH_COINS, "min", n(rules.min()), "rate", plugin.money(rate));
        }
        long pay;
        try {
            synchronized (ledger) { // nobody else may take this rate in between
                if (nextRate() != rate || book.busy(id)) {
                    return refuse(p, Result.RATE_CHANGED, "rate", plugin.money(nextRate()));
                }
                pay = book.pay(id, p.getName(), n, rate, bank.id(), before);
            }
        } catch (IOException e) {
            broken(e);
            return refuse(p, Result.FAILED);
        }
        boolean paid = bank.take(id, cost);
        try {
            book.paid(pay, paid);
        } catch (IOException e) {
            broken(e);
            known.put(pay, paid); // written as soon as the disk takes it, every second
            return refuse(p, paid ? Result.PENDING : Result.FAILED);
        }
        if (!paid) {
            return refuse(p, Result.NOT_ENOUGH_COINS, "min", n(rules.min()), "rate", plugin.money(rate));
        }
        say(p, "bourse.created", "n", n(n), "rate", plugin.money(rate), "cost", plugin.money(cost), "hours", rules.hoursText());
        plugin.sound(p, "done");
        return Result.OK;
    }

    public Result fill(Player p, long orderId, int n) {
        FillPreview v = previewFill(p, orderId, n);
        if (v.result() != Result.OK) {
            return refuse(p, v.result(), "min", n(v.min()));
        }
        if (n < v.min()) {
            return refuse(p, Result.TOO_FEW, "min", n(v.min()));
        }
        if (n > v.credits()) {
            return refuse(p, Result.NOT_ENOUGH_CREDITS, "min", n(v.min()));
        }
        if (n > v.order().left()) { // somebody sold to it in between
            return refuse(p, Result.ORDER_CHANGED, "left", n(v.order().left()), "min", n(v.min()));
        }
        BourseBook.Order o = v.order();
        UUID id = p.getUniqueId();
        long before = ledger.credits(id);
        long ownerBefore = ledger.credits(o.owner());
        try {
            if (!book.fill(orderId, id, p.getName(), n)) { // somebody was faster
                BourseBook.Order now = book.order(orderId);
                return now == null ? refuse(p, Result.NO_ORDER, "min", n(v.min()))
                        : now.left() < n ? refuse(p, Result.ORDER_CHANGED, "left", n(now.left()), "min", n(v.min())) : refuse(p, Result.NOT_ENOUGH_CREDITS, "min", n(v.min()));
            }
        } catch (IOException e) {
            broken(e);
            return refuse(p, Result.FAILED);
        }
        long coins = n * o.rate();
        credits.changed(id, before, ledger.credits(id), "exchange: sold to " + o.name());
        credits.changed(o.owner(), ownerBefore, ledger.credits(o.owner()), "exchange: bought from " + p.getName());
        money.payAll(); // his coins, written as owed: paid now, or as soon as the economy works
        say(p, "bourse.sold", "n", n(n), "player", o.name(), "coins", plugin.money(coins), "rate", plugin.money(o.rate()));
        plugin.sound(p, "done");
        Player owner = Bukkit.getPlayer(o.owner());
        if (owner != null) {
            say(owner, "bourse.bought", "n", n(n), "player", p.getName(), "coins", plugin.money(coins));
            plugin.sound(owner, "done");
            told(owner);
        }
        return Result.OK;
    }

    /** @deprecated a player may have many orders: {@link #cancel(Player, long)}. Cancels his newest. */
    @Deprecated
    public Result cancel(Player p) {
        BourseBook.Order o = book.mine(p.getUniqueId());
        return cancel(p, o == null ? 0 : o.id());
    }

    /** One of his orders ends now; what is not sold comes back as coins. */
    public Result cancel(Player p, long orderId) {
        BourseBook.Order o = book.order(orderId);
        if (o == null || !o.owner().equals(p.getUniqueId())) {
            return refuse(p, Result.NO_ORDER, "min", n(rules.min()));
        }
        try {
            if (!book.end(o.id(), "cancelled")) {
                return refuse(p, Result.NO_ORDER, "min", n(rules.min()));
            }
        } catch (IOException e) {
            broken(e);
            return refuse(p, Result.FAILED);
        }
        money.payAll();
        say(p, "bourse.cancelled", "n", n(o.left()), "coins", plugin.money(o.coins()));
        plugin.sound(p, "done");
        try {
            book.told(p.getUniqueId()); // he has just been told
        } catch (IOException e) {
            broken(e);
        }
        return Result.OK;
    }

    // ---------------------------------------------------------------- time, start, join

    /** Every second: orders whose time is up end, their coins go back. */
    public void second() {
        if (!book.paying().isEmpty()) {
            recover();
        }
        long now = System.currentTimeMillis();
        boolean any = false;
        for (BourseBook.Order o : book.orders()) {
            if (now >= expires(o)) {
                try {
                    if (book.end(o.id(), "expired")) {
                        any = true;
                        plugin.getLogger().info("Exchange: the order of " + o.name() + " ended, " + o.left() + " credits were not sold, " + o.coins() + " coins go back");
                        Player p = Bukkit.getPlayer(o.owner());
                        if (p != null) {
                            told(p);
                        }
                    }
                } catch (IOException e) {
                    broken(e);
                    return;
                }
            }
        }
        if (any) {
            money.payAll();
        }
    }

    /**
     * At the start, every second while one is open, and before every new order: payments the server died in, or whose
     * result could not be written. A known result is written first; only an unknown one is judged by the balance. One that
     * cannot be settled stays open and blocks only its own player.
     *
     * @return whether nothing is open any more
     */
    public boolean recover() {
        boolean all = true;
        for (BourseBook.Paying p : book.paying()) {
            Boolean result = known.get(p.id());
            if (result != null) {
                try {
                    book.paid(p.id(), result);
                    known.remove(p.id());
                    plugin.getLogger().info("Exchange: the order of " + p.name() + " " + (result ? "counts now" : "does not count, nothing was taken"));
                    Player owner = Bukkit.getPlayer(p.who());
                    if (owner != null && result) {
                        say(owner, "bourse.created", "n", n(p.n()), "rate", plugin.money(p.rate()), "cost", plugin.money(p.cents() / 100D), "hours", rules.hoursText());
                    }
                } catch (IOException e) {
                    all = false; // still no disk: next second
                }
                continue;
            }
            Bank bank = plugin.bank(p.bank());
            double now = bank == null ? Double.NaN : bank.balance(p.who());
            Settled s = Double.isNaN(now) ? Settled.UNCLEAR : settle(p, now);
            if (s == Settled.UNCLEAR) {
                all = false;
                if (System.currentTimeMillis() - warned > 600_000) {
                    warned = System.currentTimeMillis();
                    plugin.getLogger().warning("Exchange: a payment of " + p.cents() / 100D + " by " + p.name() + " (" + p.who() + ") for an order of " + p.n() + " credits is open since the server stopped. "
                            + (bank == null ? "The economy " + p.bank() + " is not there now." : "The balance was " + p.before() + " and is " + now + ", so it is not clear whether it was taken.")
                            + " It stays open (he cannot order until then); please look yourself.");
                }
                continue;
            }
            try {
                book.paid(p.id(), s == Settled.PAID);
                plugin.getLogger().info("Exchange: the order of " + p.name() + " that was being paid when the server stopped " + (s == Settled.PAID ? "counts" : "does not count, nothing was taken"));
            } catch (IOException e) {
                broken(e);
                all = false;
            }
        }
        return all;
    }

    /** By the balance: the sum is gone, it is there, or neither. */
    public static Settled settle(BourseBook.Paying p, double now) {
        if (Math.abs(now - (p.before() - p.cents() / 100D)) < 0.005) {
            return Settled.PAID;
        }
        return Math.abs(now - p.before()) < 0.005 ? Settled.NOT_PAID : Settled.UNCLEAR;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        plugin.sched().entityLater(p, () -> told(p, true), 40L);
    }

    private void told(Player p) {
        told(p, false);
    }

    /** Everything that happened while he was away, in a few lines. @param away he has just come: a summary even of one */
    private void told(Player p, boolean away) {
        List<BourseBook.Note> notes = book.notes(p.getUniqueId());
        if (notes.isEmpty()) {
            return;
        }
        if (away || notes.size() > 1) {
            int bought = 0;
            long spent = 0;
            long back = 0;
            int people = 0;
            java.util.Set<String> who = new java.util.HashSet<>();
            for (BourseBook.Note n : notes) {
                if (n.kind().equals("bought")) {
                    bought += n.n();
                    spent += n.coins();
                    who.add(n.who());
                } else {
                    back += n.coins();
                }
            }
            people = who.size();
            if (bought > 0) {
                say(p, "bourse.away-bought", "n", n(bought), "people", n(people), "coins", plugin.money(spent));
            }
            if (back > 0) {
                say(p, "bourse.away-back", "coins", plugin.money(back));
            }
        } else {
            BourseBook.Note n = notes.get(0);
            if (!n.kind().equals("bought")) {
                say(p, n.kind().equals("cancelled") ? "bourse.refund-cancelled" : "bourse.refund-expired", "n", n(n.n()), "coins", plugin.money(n.coins()));
            }
        }
        try {
            book.told(p.getUniqueId());
        } catch (IOException e) {
            broken(e);
        }
    }

    private void broken(IOException e) {
        plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, nothing has changed", e);
    }
}
