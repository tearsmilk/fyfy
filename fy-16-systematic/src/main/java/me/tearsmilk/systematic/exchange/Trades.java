package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Money that the players owe each other: coins of a trade, and what is left of the time when pebbles could be ordered. It
 * lies with another plugin, so every payment is written down before it and after it, and after a crash in between the balance tells whether
 * it has happened. No Bukkit.
 */
public final class Trades {

    private static final long PAUSE = 60_000_000_000L;
    private final Ledger ledger;
    private final Function<String, Bank> banks;
    private final Logger logger;
    /** Whom the money plugin has refused, and when. */
    private final Map<UUID, Long> refused = new HashMap<>();
    private boolean warned;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Trades(Ledger ledger, Function<String, Bank> banks, Logger logger) {
        this.ledger = ledger;
        this.banks = banks;
        this.logger = logger;
    }

    private void failed(IOException e) {
        logger.severe("data/exchange.txt cannot be written, is the disk full? Nothing is paid until it works: " + e);
    }

    /** Ends all orders. The money of each one is owed to its buyer from then on. */
    public void closeOrders() {
        if (!recover()) { // first: it may find out that one more order was paid
            return;
        }
        try {
            ledger.closeOrders().forEach(o -> logger.info("The order of " + ledger.name(o.buyer()) + " (" + o.buyer() + ") for " + o.left() + " pebbles is closed, orders are gone. He gets back "
                    + o.left() * o.unit() / 100D));
        } catch (IOException e) {
            failed(e);
        }
    }

    /** Pays everybody what he is owed, also players who are away. What does not work is tried again after a minute. */
    public void payAll() {
        Map<UUID, Long> due = ledger.due();
        if (due.isEmpty() && ledger.paying().isEmpty() || !recover()) { // first: it may find out that somebody has his money already
            return;
        }
        due = ledger.due();
        Bank bank = due.isEmpty() ? null : banks.apply("");
        if (bank == null) {
            if (!due.isEmpty() && !warned) {
                warned = true;
                logger.warning(due.size() + " players are owed money, but there is no economy. They get it as soon as there is one");
            }
            return;
        }
        long nano = System.nanoTime();
        due.forEach((who, all) -> {
            long cents = bank.whole() ? all / 100 * 100 : all;
            Long last = refused.get(who);
            double before = cents <= 0 || last != null && nano - last < PAUSE ? Double.NaN : bank.balance(who);
            if (Double.isNaN(before)) {
                return;
            }
            try {
                long id = ledger.pay(who, cents, bank.id(), before);
                boolean done = bank.give(who, cents / 100D);
                ledger.paid(id, done);
                if (done) {
                    refused.remove(who);
                    logger.info(ledger.name(who) + " (" + who + ") got " + cents / 100D + " that he was owed");
                } else {
                    refused.put(who, nano);
                    logger.warning("The economy " + bank.id() + " refused to pay " + cents / 100D + " to " + ledger.name(who) + " (" + who + "). It is tried again every minute");
                }
            } catch (IOException e) {
                failed(e);
            }
        });
    }

    /**
     * Takes money for a trade out of his pocket. It is with the trade then, and goes on with it or comes back.
     *
     * @return false when he does not have it, or it is not certain; then nothing was taken or {@link #recover} finds out
     */
    public boolean take(long trade, UUID who, long cents) {
        Bank bank = banks.apply("");
        double before = bank == null || !recover() ? Double.NaN : bank.balance(who);
        if (Double.isNaN(before) || before < cents / 100D) {
            return false;
        }
        try {
            long id = ledger.trades().coin(trade, who, cents, bank.id(), before);
            boolean paid = bank.take(who, cents / 100D);
            ledger.trades().coin(id, paid);
            return paid;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.005;
    }

    /** What was in the middle when the server died. @return whether nothing is open any more */
    public boolean recover() {
        try {
            for (Ledger.Try t : ledger.holding()) {
                double now = now(t);
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean paid = same(now, t.before() - t.cents() / 100D);
                ledger.order(t.id(), paid);
                if (!paid && !same(now, t.before())) {
                    unclear(t, now, "was paying " + t.cents() / 100D + " for an order. There is no order now");
                }
            }
            for (TradeBook.Coin c : ledger.trades().coins()) {
                Bank bank = banks.apply(c.bank());
                double now = bank == null ? Double.NaN : bank.balance(c.who());
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean paid = same(now, c.before() - c.cents() / 100D);
                ledger.trades().coin(c.id(), paid);
                if (!paid && !same(now, c.before())) {
                    logger.warning("The server died while " + ledger.name(c.who()) + " (" + c.who() + ") was paying " + c.cents() / 100D + " in a trade. The balance was " + c.before()
                            + " before and is " + now + " now, so it is not clear whether the money has moved. Nothing is given back. Please look yourself.");
                }
            }
            for (Ledger.Try t : ledger.paying()) {
                double now = now(t);
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean before = same(now, t.before());
                ledger.paid(t.id(), !before);
                if (!before && !same(now, t.before() + t.cents() / 100D)) {
                    unclear(t, now, "got " + t.cents() / 100D + " that he was owed. It is not paid a second time");
                } else if (!before) {
                    logger.info(ledger.name(t.who()) + " (" + t.who() + ") had got the " + t.cents() / 100D + " he was owed when the server died");
                }
            }
            return true;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }

    private double now(Ledger.Try t) {
        Bank bank = banks.apply(t.bank());
        return bank == null ? Double.NaN : bank.balance(t.who());
    }

    private void unclear(Ledger.Try t, double now, String what) {
        logger.warning("The server died while " + ledger.name(t.who()) + " " + what + ". The balance was " + t.before() + " before and is " + now
                + " now, so it is not clear whether the money has moved. Please look yourself.");
    }
}
