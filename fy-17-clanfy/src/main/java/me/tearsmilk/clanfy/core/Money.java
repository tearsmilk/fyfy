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

    /** LATER = he has paid, and it is written down as soon as the disk works again. */
    public enum Result { DONE, NO_BANK, NOT_ENOUGH, FAILED, LATER }

    private static final long PAUSE = 60_000_000_000L;
    private final Book book;
    private final Function<String, Bank> banks;
    private final Logger logger;
    /** Whom the money plugin has refused, and when. */
    private final Map<UUID, Long> refused = new HashMap<>();
    /** Whether the coins of a payment have moved, when that could not be written down. */
    private final Map<Long, Boolean> known = new HashMap<>();
    /** Payments whose economy is not here, since when. */
    private final Map<Long, Long> waiting = new HashMap<>();
    private boolean warned;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Money(Book book, Function<String, Bank> banks, Logger logger) {
        this.book = book;
        this.banks = banks;
        this.logger = logger;
    }

    void failed(IOException e) {
        if (e instanceof Book.Refused) {
            logger.warning("A change of a clan was refused, nothing has changed: " + e.getMessage());
        } else {
            logger.severe("data/clans.txt cannot be written, is the disk full? Nothing is changed until it works: " + e);
        }
    }

    /**
     * From his pocket into a clan.
     *
     * @param clan 0 = for a new one that he leads
     */
    public Result take(UUID who, String name, long coins, long clan, String newName) {
        Bank bank = banks.apply("");
        double before = bank == null || !ready(who) ? Double.NaN : bank.balance(who);
        if (Double.isNaN(before)) {
            return Result.NO_BANK;
        }
        if (before < coins) {
            return Result.NOT_ENOUGH;
        }
        long id;
        try {
            id = book.take(who, name, coins, bank.id(), before, clan, newName);
        } catch (IOException e) {
            failed(e);
            return Result.FAILED;
        }
        boolean paid = coins == 0 || bank.take(who, coins);
        try {
            book.taken(id, paid);
            return paid ? Result.DONE : Result.FAILED;
        } catch (IOException e) {
            known.put(id, paid);
            failed(e);
            return paid ? Result.LATER : Result.FAILED;
        }
    }

    /** Whether his coins can move now: there is an economy, the file can be written, and nothing of his is open there. */
    public boolean ready(UUID who) {
        Bank bank = banks.apply("");
        return bank != null && recover() && book.taking().stream().noneMatch(t -> t.who().equals(who) && t.bank().equals(bank.id()))
                && book.paying().stream().noneMatch(p -> p.who().equals(who) && p.bank().equals(bank.id()));
    }

    /** Pays everybody what he is owed, also players who are away. What does not work is tried again after a minute. */
    public void payAll() {
        Map<UUID, Long> due = book.due();
        if (due.isEmpty() && book.paying().isEmpty() && book.taking().isEmpty() || !recover()) { // first: it may find out that somebody has his money already
            return;
        }
        due = book.due();
        for (Book.Pay p : book.paying()) { // whether he has got that part is not known yet
            due.computeIfPresent(p.who(), (k, v) -> v <= p.coins() ? null : v - p.coins());
        }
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
            long id;
            try {
                id = book.pay(who, coins, bank.id(), before);
            } catch (IOException e) {
                failed(e);
                return;
            }
            boolean done = bank.give(who, coins);
            if (done) {
                refused.remove(who);
            } else {
                refused.put(who, nano);
                logger.warning("The economy " + bank.id() + " refused to pay " + coins + " to " + book.name(who) + " (" + who + "). It is tried again every minute");
            }
            try {
                book.paid(id, done);
            } catch (IOException e) {
                known.put(id, done);
                failed(e);
            }
        });
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.005;
    }

    /**
     * Closes what was in the middle when the server died or the disk was full. What belongs to an economy that is not here
     * stays open; the others do not wait for it.
     *
     * @return false when the file cannot be written
     */
    public boolean recover() {
        try {
            for (Book.Take t : book.taking()) {
                Boolean paid = known.get(t.id());
                if (paid == null) {
                    double now = now(t.id(), t.bank(), t.who());
                    if (Double.isNaN(now)) {
                        continue;
                    }
                    paid = same(now, t.before() - t.coins());
                    book.taken(t.id(), paid);
                    if (!paid && !same(now, t.before())) {
                        unclear(t.who(), t.before(), now, "was paying " + t.coins() + (t.clan() == 0 ? " for the new clan " + t.name() : " into the treasury of a clan") + ". It does not count");
                    }
                } else {
                    book.taken(t.id(), paid);
                }
                known.remove(t.id());
            }
            for (Book.Pay p : book.paying()) {
                Boolean paid = known.get(p.id());
                if (paid == null) {
                    double now = now(p.id(), p.bank(), p.who());
                    if (Double.isNaN(now)) {
                        continue;
                    }
                    paid = !same(now, p.before());
                    book.paid(p.id(), paid);
                    if (paid && !same(now, p.before() + p.coins())) {
                        unclear(p.who(), p.before(), now, "got " + p.coins() + " from the treasury of a clan. It is not paid a second time");
                    }
                } else {
                    book.paid(p.id(), paid);
                }
                known.remove(p.id());
            }
            return true;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }

    /** NaN when that economy cannot be asked; after a while it is said once. */
    private double now(long payment, String id, UUID who) {
        Bank bank = banks.apply(id);
        double now = bank == null ? Double.NaN : bank.balance(who);
        if (!Double.isNaN(now)) {
            waiting.remove(payment);
        } else if (System.nanoTime() - waiting.computeIfAbsent(payment, k -> System.nanoTime()) > PAUSE) {
            waiting.put(payment, Long.MAX_VALUE / 2 + System.nanoTime()); // not again
            logger.warning("The server died while coins of " + book.name(who) + " (" + who + ") were moving, and the economy \"" + id + "\" that knows whether they have is not here. "
                    + "That payment waits for it, everything else goes on.");
        }
        return now;
    }

    private void unclear(UUID who, double before, double now, String what) {
        logger.warning("The server died while " + book.name(who) + " (" + who + ") " + what + ". The balance was " + before + " before and is " + now
                + " now, so it is not clear whether the money has moved. Please look yourself.");
    }
}
