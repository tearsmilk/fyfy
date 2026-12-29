package me.tearsmilk.systematic.bourse.gui;

/** How many credits: the buttons of the amount windows, the least and the most. No Bukkit. */
public final class Steps {

    /** The buttons from the left to the right: red ones take away, green ones add. */
    public static final int[] BUTTONS = {-50, -25, -10, -5, 5, 10, 25, 50};

    private Steps() {}

    /** The amount after a button, kept between the least and the most; the least when even that is too much (the window then says why). */
    public static long change(long now, long by, long least, long most) {
        return Math.max(least, Math.min(now + by, Math.max(least, most)));
    }

    /** The amount after the window was drawn again: somebody else may have sold or bought meanwhile. */
    public static long keep(long now, long least, long most) {
        return change(now, 0, least, most);
    }

    /** How many credits so many coins buy at this rate. */
    public static long affordable(double coins, long rate) {
        if (rate <= 0 || !(coins > 0)) {
            return 0;
        }
        double n = Math.floor(coins / rate);
        return n >= Long.MAX_VALUE ? Long.MAX_VALUE : (long) n;
    }

    /** The most he can sell into an order: what he has, and no more than it still wants. */
    public static long sellable(long credits, long wanted) {
        return Math.max(0, Math.min(credits, wanted));
    }

    /** Coins for so many credits; -1 when that is more than a number can hold. */
    public static long coins(long credits, long rate) {
        try {
            return Math.multiplyExact(credits, rate);
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    /** The label of a button: "-50", "+5". */
    public static String label(int by) {
        return by > 0 ? "+" + by : String.valueOf(by);
    }

    /** The size of a stack that shows a number: 1 to 64. */
    public static int stack(long n) {
        return (int) Math.max(1, Math.min(64, n));
    }

    /** 1,250,005: groups of three with a comma, as the owner's pictures show it. */
    public static String number(long n) {
        String digits = Long.toString(Math.abs(n));
        StringBuilder b = new StringBuilder(n < 0 ? "-" : "");
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                b.append(',');
            }
            b.append(digits.charAt(i));
        }
        return b.toString();
    }

    /** Parts of the time that is left: {hours, minutes}. */
    public static long[] left(long millis) {
        long m = Math.max(0, millis + 59_999) / 60_000; // 20 seconds left is still a minute
        return new long[] {m / 60, m % 60};
    }

    /** How many pages so many things fill: at least one. */
    public static int pages(int things, int perPage) {
        return Math.max(1, (things + perPage - 1) / perPage);
    }

    /** The page he was on, still there when things went away. */
    public static int page(int page, int pages) {
        return Math.max(0, Math.min(page, pages - 1));
    }
}
