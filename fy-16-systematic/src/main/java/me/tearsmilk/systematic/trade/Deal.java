package me.tearsmilk.systematic.trade;

/**
 * Who offers how many coins and who is ready. Side 0 and 1. The time is given in milliseconds. No Bukkit.
 */
public final class Deal {

    public enum Click { READY, NOT_READY, TOO_SOON }

    /** The second click of a double click is not meant as "not ready after all". */
    private static final long DOUBLE = 300;
    /** So long after a change of the other one nobody can say ready: his finger may already have been on its way. */
    private static final long LOOK = 1000;
    private final long countdown;
    private final long[] coins = new long[2];
    private final boolean[] ready = new boolean[2];
    private final long[] clicked = {Long.MIN_VALUE / 2, Long.MIN_VALUE / 2};
    private final long[] changed = {Long.MIN_VALUE / 2, Long.MIN_VALUE / 2};
    /** When it happens, 0 = not both are ready. */
    private long end;

    public Deal(long countdown) {
        this.countdown = countdown;
    }

    /** This side has changed its offer: nobody is ready any more. @return whether somebody was */
    public boolean change(int side, long now) {
        boolean any = ready[0] || ready[1];
        ready[0] = ready[1] = false;
        end = 0;
        changed[side] = now;
        return any;
    }

    /** @return whether that is another sum than before */
    public boolean coins(int side, long sum) {
        long next = Math.max(0, sum);
        boolean other = next != coins[side];
        coins[side] = next;
        return other;
    }

    public long coins(int side) {
        return coins[side];
    }

    public Click click(int side, long now) {
        if (now - clicked[side] < DOUBLE) {
            return ready[side] ? Click.READY : Click.NOT_READY;
        }
        clicked[side] = now;
        if (!ready[side] && now - changed[1 - side] < LOOK) {
            return Click.TOO_SOON;
        }
        ready[side] = !ready[side];
        end = ready[0] && ready[1] ? now + countdown : 0;
        return ready[side] ? Click.READY : Click.NOT_READY;
    }

    public boolean ready(int side) {
        return ready[side];
    }

    /** Whether the other one has just changed something. */
    public boolean justChanged(int side, long now) {
        return now - changed[side] < 3000;
    }

    /** Until it happens, rounded up; 0 = it does not run. */
    public int seconds(long now) {
        return end == 0 ? 0 : (int) Math.max(1, (end - now + 999) / 1000);
    }

    public boolean due(long now) {
        return end != 0 && now >= end;
    }

    /** What arrives of a sum. @param tax percent */
    public static long after(long coins, double tax) {
        return (long) Math.floor(coins * (100 - Math.max(0, Math.min(100, tax))) / 100 + 1e-9);
    }

    /** What this side gets in the end, below 0 = it pays. Only the difference moves. */
    public long net(int side, double tax) {
        return after(coins[1 - side], tax) - coins[side];
    }
}
