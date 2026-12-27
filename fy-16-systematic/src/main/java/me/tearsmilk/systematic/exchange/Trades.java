package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * The money of the orders. It lies with another plugin, so every payment is written down before it and after it, and
 * after a crash in between the balance tells whether it has happened. No Bukkit.
 */
public final class Trades {

    public enum No { NONE, CLOSED, MONEY, FAILED }

    private final Ledger ledger;
    private final Function<String, Bank> banks;
    private final Logger logger;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Trades(Ledger ledger, Function<String, Bank> banks, Logger logger) {
        this.ledger = ledger;
        this.banks = banks;
        this.logger = logger;
    }

    /** Takes the money for all of them and puts up the order. @param unit hundredths for one. @return NONE = it stands */
    public No order(UUID buyer, String name, int n, long unit) {
        Bank bank = banks.apply("");
        if (bank == null || !recover()) {
            return No.CLOSED;
        }
        double before = bank.balance(buyer);
        if (Double.isNaN(before)) {
            return No.CLOSED;
        }
        if (before < n * unit / 100D) {
            return No.MONEY;
        }
        try {
            long id = ledger.hold(buyer, name, n, unit, bank.id(), before);
            boolean paid = bank.take(buyer, n * unit / 100D);
            ledger.order(id, paid);
            return paid ? No.NONE : No.MONEY;
        } catch (IOException e) {
            failed(e); // recover() looks at the balance and finds out
            return No.FAILED;
        }
    }

    private void failed(IOException e) {
        logger.severe("data/exchange.txt cannot be written, is the disk full? The exchange is closed until it works: " + e);
    }

    /** Pays everybody what he is owed, also players who are away. What does not work is tried again the next time. */
    public void payAll() {
        if (!recover()) { // first: it may find out that somebody has his money already
            return;
        }
        Map<UUID, Long> due = ledger.due();
        Bank bank = due.isEmpty() ? null : banks.apply("");
        if (bank == null) {
            return;
        }
        due.forEach((who, all) -> {
            long cents = bank.whole() ? all / 100 * 100 : all;
            double before = bank.balance(who);
            if (cents <= 0 || Double.isNaN(before)) {
                return;
            }
            try {
                long id = ledger.pay(who, cents, bank.id(), before);
                ledger.paid(id, bank.give(who, cents / 100D));
            } catch (IOException e) {
                failed(e);
            }
        });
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
            for (Ledger.Try t : ledger.paying()) {
                double now = now(t);
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean before = same(now, t.before());
                ledger.paid(t.id(), !before);
                if (!before && !same(now, t.before() + t.cents() / 100D)) {
                    unclear(t, now, "got " + t.cents() / 100D + " from the exchange. It is not paid a second time");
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
