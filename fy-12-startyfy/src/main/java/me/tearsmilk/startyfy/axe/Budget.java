package me.tearsmilk.startyfy.axe;

/**
 * The time all axes together may take from one tick. Folia ticks its regions separately, there each piece of work
 * has its own share.
 */
final class Budget {

    volatile long nanos = 10_000_000L;
    private final ThreadLocal<long[]> mine = ThreadLocal.withInitial(() -> new long[2]);
    private volatile long tick;

    void tick() {
        tick++;
    }

    private long[] now() {
        long[] m = mine.get(); // one server thread = one shared budget; region threads have one each
        if (m[0] != tick) {
            m[0] = tick;
            m[1] = 0;
        }
        return m;
    }

    long left() {
        return Math.max(0, nanos - now()[1]);
    }

    void spent(long n) {
        now()[1] += n;
    }
}
