package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Money against pebbles. The money lies with another plugin, so a payment is written down before it and after it, and
 * after a crash in between the balance tells whether it has happened. No Bukkit.
 */
public final class Trades {

    public enum No { NONE, CLOSED, CHANGED, MONEY, FAILED }

    /**
     * @param no NONE = it is done
     * @param id of the offer or of the purchase
     */
    public record Result(No no, long id) {}

    private final Ledger ledger;
    private final Function<String, Bank> banks;
    private final Logger logger;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Trades(Ledger ledger, Function<String, Bank> banks, Logger logger) {
        this.ledger = ledger;
        this.banks = banks;
        this.logger = logger;
    }

    /** In money without fractions everything is rounded up to whole ones. */
    private static long fit(long cents, Bank bank) {
        return bank.whole() ? (cents + 99) / 100 * 100 : cents;
    }

    /** What the buyer pays for these, hundredths; 0 = they are not there any more or there is no money at all. */
    public long cost(List<Ledger.Fill> fills) {
        Bank bank = banks.apply("");
        return bank == null ? 0 : fit(ledger.cost(fills), bank);
    }

    /** @param percent of the whole offer, for putting it up */
    public long fee(int n, long unit, double percent) {
        Bank bank = banks.apply("");
        return bank == null || percent <= 0 ? 0 : fit(Math.round(n * unit * percent / 100), bank);
    }

    /**
     * Puts pebbles up; they have to leave the inventory of the seller now.
     *
     * @param unit hundredths for one
     * @param prev the number the player carries, see {@link Ledger}
     */
    public Result sell(UUID seller, String name, int n, long unit, double percent, long prev) {
        Bank bank = banks.apply("");
        if (bank == null || !recover()) {
            return new Result(No.CLOSED, 0);
        }
        long fee = fee(n, unit, percent);
        long paid = 0;
        try {
            if (fee > 0) {
                double before = bank.balance(seller);
                if (Double.isNaN(before) || before < fee / 100D) {
                    return new Result(No.MONEY, 0);
                }
                paid = ledger.fee(seller, fee, bank.id(), before);
                if (!bank.take(seller, fee / 100D)) {
                    ledger.noOffer(paid, false);
                    return new Result(No.MONEY, 0);
                }
            }
            return new Result(No.NONE, ledger.offer(seller, name, n, unit, prev, paid));
        } catch (IOException e) {
            return failed(e); // recover() gives the fee back
        }
    }

    /**
     * The pebbles are in the box of the buyer afterwards, the sellers are owed the money.
     *
     * @param most what he has agreed to; when it costs more by now nothing happens
     */
    public Result buy(UUID buyer, String name, List<Ledger.Fill> fills, long most) {
        Bank bank = banks.apply("");
        if (bank == null || !recover()) {
            return new Result(No.CLOSED, 0);
        }
        long cost = cost(fills);
        if (!ledger.there(fills, buyer) || cost == 0 || cost > most) {
            return new Result(No.CHANGED, 0);
        }
        double before = bank.balance(buyer);
        if (Double.isNaN(before)) {
            return new Result(No.CLOSED, 0);
        }
        if (before < cost / 100D) {
            return new Result(No.MONEY, 0);
        }
        long id;
        try {
            id = ledger.buy(buyer, name, fills, cost, bank.id(), before);
        } catch (IOException e) {
            return failed(e);
        }
        try {
            if (!bank.take(buyer, cost / 100D)) {
                ledger.fail(id);
                return new Result(No.MONEY, 0);
            }
            ledger.bought(id);
            return new Result(No.NONE, id);
        } catch (IOException e) {
            return failed(e); // recover() looks at the balance and finds out
        }
    }

    private Result failed(IOException e) {
        logger.severe("data/exchange.txt cannot be written, is the disk full? Nothing is sold until it works: " + e);
        return new Result(No.FAILED, 0);
    }

    /** Told about every payment. */
    public interface Paid {
        void on(UUID seller, long cents);
    }

    /** Pays everybody what he is owed, also players who are away. What does not work is tried again the next time. */
    public void payAll(Paid paid) {
        Bank bank = banks.apply("");
        if (bank == null || !recover()) {
            return;
        }
        for (Map.Entry<UUID, Long> e : ledger.due().entrySet()) {
            long cents = bank.whole() ? e.getValue() / 100 * 100 : e.getValue();
            double before = bank.balance(e.getKey());
            if (cents <= 0 || Double.isNaN(before)) {
                continue;
            }
            try {
                long id = ledger.pay(e.getKey(), cents, bank.id(), before);
                boolean done = bank.give(e.getKey(), cents / 100D);
                ledger.paid(id, done);
                if (done) {
                    paid.on(e.getKey(), cents);
                }
            } catch (IOException x) {
                failed(x);
                return;
            }
        }
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.005;
    }

    /** What was in the middle when the server died. @return whether nothing is open any more */
    public boolean recover() {
        try {
            for (Ledger.Try t : ledger.buying()) {
                Bank bank = banks.apply(t.bank());
                double now = bank == null ? Double.NaN : bank.balance(t.who());
                double sum = t.cents() / 100D;
                if (Double.isNaN(now)) {
                    return false;
                }
                if (same(now, t.before() - sum)) {
                    ledger.bought(t.id());
                    logger.info("The server died while " + ledger.name(t.who()) + " was buying " + t.amount() + " pebbles. He had paid, they are in his box.");
                } else {
                    ledger.fail(t.id());
                    if (!same(now, t.before())) {
                        logger.warning("The server died while " + ledger.name(t.who()) + " was buying " + t.amount() + " pebbles for " + sum + ". He had " + t.before() + " before and has " + now
                                + " now, so it is not clear whether he has paid. He got nothing, please look yourself.");
                    }
                }
            }
            for (Ledger.Try t : ledger.fees()) {
                Bank bank = banks.apply(t.bank());
                double now = bank == null ? Double.NaN : bank.balance(t.who());
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean paid = same(now, t.before() - t.cents() / 100D);
                ledger.noOffer(t.id(), paid);
                if (!paid && !same(now, t.before())) {
                    logger.warning("The server died while " + ledger.name(t.who()) + " was paying " + t.cents() / 100D + " for an offer. He had " + t.before() + " before and has " + now
                            + " now, so it is not clear whether he has paid. Please look yourself.");
                }
            }
            for (Ledger.Try t : ledger.paying()) {
                Bank bank = banks.apply(t.bank());
                double now = bank == null ? Double.NaN : bank.balance(t.who());
                double sum = t.cents() / 100D;
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean before = same(now, t.before());
                ledger.paid(t.id(), !before);
                if (!before && !same(now, t.before() + sum)) {
                    logger.warning("The server died while " + ledger.name(t.who()) + " was paid " + sum + " for pebbles. He had " + t.before() + " before and has " + now
                            + " now, so it is not clear whether he got it. It is not paid a second time, please look yourself.");
                }
            }
            return true;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }
}
