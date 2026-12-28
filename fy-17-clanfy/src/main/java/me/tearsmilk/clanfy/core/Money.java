package me.tearsmilk.clanfy.core;

import me.tearsmilk.clanfy.money.Bank;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Coins between the pockets of the players and the clans. Every payment is written down before it and after it, and after a
 * crash in between the balance tells whether it has happened. Main thread. No Bukkit.
 */
public final class Money {

    public enum Result { DONE, NO_BANK, NOT_ENOUGH, FAILED }

    private static final long PAUSE = 60_000_000_000L;
    private final Book book;
    private final Function<String, Bank> banks;
    private final Logger logger;
    /** Whom the money plugin has refused, and when. */
    private final Map<UUID, Long> refused = new HashMap<>();
    private boolean warned;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Money(Book book, Function<String, Bank> banks, Logger logger) {
        this.book = book;
        this.banks = banks;
        this.logger = logger;
    }

    void failed(IOException e) {
        logger.severe("data/clans.txt cannot be written, is the disk full? Nothing is changed until it works: " + e);
    }

    /**
     * From his pocket into a clan.
     *
     * @param clan 0 = for a new one that he leads
     */
    public Result take(UUID who, String name, long coins, long clan, String newName) {
        Bank bank = banks.apply("");
        double before = bank == null || !recover() ? Double.NaN : bank.balance(who);
        if (Double.isNaN(before)) {
            return Result.NO_BANK;
        }
        if (before < coins) {
            return Result.NOT_ENOUGH;
        }
        try {
            long id = book.take(who, name, coins, bank.id(), before, clan, newName);
            boolean paid = coins == 0 || bank.take(who, coins);
            book.taken(id, paid);
            return paid ? Result.DONE : Result.FAILED;
        } catch (IOException e) {
            failed(e);
            return Result.FAILED;
        }
    }

    /** Whether coins can move now. */
    public boolean ready() {
        return banks.apply("") != null && recover();
    }

    /** Pays everybody what he is owed, also players who are away. What does not work is tried again after a minute. */
    public void payAll() {
        Map<UUID, Long> due = book.due();
        if (due.isEmpty() && book.paying().isEmpty() && book.taking().isEmpty() || !recover()) { // first: it may find out that somebody has his money already
            return;
        }
        due = book.due();
        Bank bank = due.isEmpty() ? null : banks.apply("");
        if (bank == null) {
            if (!due.isEmpty() && !warned) {
                warned = true;
                logger.warning(due.size() + " players are owed coins of a clan, but there is no economy. They get them as soon as there is one");
            }
            return;
        }
        long nano = System.nanoTime();
        due.forEach((who, coins) -> {
            Long last = refused.get(who);
            double before = last != null && nano - last < PAUSE ? Double.NaN : bank.balance(who);
            if (Double.isNaN(before)) {
                return;
            }
            try {
                long id = book.pay(who, coins, bank.id(), before);
                boolean done = bank.give(who, coins);
                book.paid(id, done);
                if (done) {
                    refused.remove(who);
                } else {
                    refused.put(who, nano);
                    logger.warning("The economy " + bank.id() + " refused to pay " + coins + " to " + book.name(who) + " (" + who + "). It is tried again every minute");
                }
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
            for (Book.Take t : book.taking()) {
                double now = now(t.bank(), t.who());
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean paid = same(now, t.before() - t.coins());
                book.taken(t.id(), paid);
                if (!paid && !same(now, t.before())) {
                    unclear(t.who(), t.before(), now, "was paying " + t.coins() + (t.clan() == 0 ? " for the new clan " + t.name() : " into the treasury of a clan") + ". It does not count");
                }
            }
            for (Book.Pay p : book.paying()) {
                double now = now(p.bank(), p.who());
                if (Double.isNaN(now)) {
                    return false;
                }
                boolean before = same(now, p.before());
                book.paid(p.id(), !before);
                if (!before && !same(now, p.before() + p.coins())) {
                    unclear(p.who(), p.before(), now, "got " + p.coins() + " from the treasury of a clan. It is not paid a second time");
                }
            }
            return true;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }

    private double now(String id, UUID who) {
        Bank bank = banks.apply(id);
        return bank == null ? Double.NaN : bank.balance(who);
    }

    private void unclear(UUID who, double before, double now, String what) {
        logger.warning("The server died while " + book.name(who) + " (" + who + ") " + what + ". The balance was " + before + " before and is " + now
                + " now, so it is not clear whether the money has moved. Please look yourself.");
    }
}
