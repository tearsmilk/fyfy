package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.core.Lot;

import java.util.Collection;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;

/** The rules of the market (lots with a fixed price) that need no server: prices, the piece counter, who may buy. No Bukkit. */
public final class MarketRules {

    /**
     * /ah sell auto: the cheapest piece less {@code minus}, or less {@code smallMinus} when that piece costs less than
     * {@code border}; then kept between {@code min} and {@code max}.
     */
    public record Auto(long minus, long smallMinus, long border, long min, long max) {

        public static final Auto DEFAULT = new Auto(1000, 100, 1000, 1, 50_000_000);

        /** Titles only know the limit of all prices. */
        Auto upTo(long most) {
            return new Auto(minus, smallMinus, border, 1, Math.max(1, most));
        }
    }

    private MarketRules() {}

    /** "full", and the Russian words for it. */
    public static boolean isFull(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        return w.equals("full") || w.equals("фулл") || w.equals("полностью");
    }

    /** The price of all pieces: one piece times the amount, unless it is for all; -1 when that is too much or nothing. */
    public static long total(long price, boolean full, int amount, long max) {
        long total;
        try {
            total = full ? price : Math.multiplyExact(price, (long) Math.max(1, amount));
        } catch (ArithmeticException e) {
            return -1;
        }
        return total < 1 || total > max ? -1 : total;
    }

    /**
     * A price for all pieces that leaves less than 1 coin for a piece: buying them one by one, the last ones would be
     * free. Only whole lots may cost so little.
     */
    public static boolean tooCheap(long total, boolean full, int amount) {
        return !full && amount > 1 && total < amount;
    }

    /** What one piece of a lot costs, as the tooltip shows it. */
    public static long unit(Lot lot) {
        return lot.cost(1);
    }

    /**
     * The price of one piece for /ah sell auto; -1 when nobody else sells the same.
     *
     * @param same whether a lot is the same thing as the one in his hand
     * @param seller his own lots do not count: he would only undercut himself
     */
    public static long auto(Collection<Lot> lots, Predicate<Lot> same, UUID seller, long now, Auto o) {
        long cheapest = -1;
        for (Lot l : lots) {
            if (!l.bids() && l.ends() > now && l.amount() > 0 && !l.seller().equals(seller) && same.test(l)) {
                long u = unit(l);
                cheapest = cheapest < 0 ? u : Math.min(cheapest, u);
            }
        }
        if (cheapest < 0) {
            return -1;
        }
        long price = cheapest - (cheapest < o.border() ? o.smallMinus() : o.minus());
        return Math.max(Math.max(1, o.min()), Math.min(o.max(), price));
    }

    /** The counter of the piece menu: from 1 to all. */
    public static int pieces(int now, int change, int amount) {
        long n = (long) now + change;
        return (int) Math.max(1, Math.min(Math.max(1, amount), n));
    }

    /** Whether he may buy only some of it: not when it is for all, and not when there is only one. */
    public static boolean pieces(Lot lot) {
        return !lot.full() && !lot.bids() && lot.amount() > 1;
    }

    /** Why he cannot buy so many pieces, as the name of a text; null when he can. */
    public static String refusal(Lot lot, UUID buyer, int n, long now) {
        if (lot == null || lot.bids() || lot.ends() <= now) {
            return "gone";
        }
        if (lot.seller().equals(buyer)) {
            return "own";
        }
        if (n < 1 || n > lot.amount()) {
            return "changed";
        }
        if (n < lot.amount() && lot.full()) {
            return "only-whole";
        }
        return null;
    }

    /** Parts of the time that is left: {hours, minutes, seconds}; days count as hours. */
    public static long[] parts(long millis) {
        long s = Math.max(0, millis) / 1000;
        return new long[] {s / 3600, s / 60 % 60, s % 60};
    }
}
