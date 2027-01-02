package me.tearsmilk.startyfy.premium;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** So many times per key in a window of time. */
final class Rate {

    private final long window;
    /** {start of the window, count} */
    private final Map<String, long[]> counts = new ConcurrentHashMap<>();

    Rate(long window) {
        this.window = window;
    }

    boolean allow(String key, int max) {
        long now = System.currentTimeMillis();
        long[] c = counts.compute(key, (k, was) -> was == null || now - was[0] > window ? new long[] {now, 1} : new long[] {was[0], was[1] + 1});
        return c[1] <= max;
    }

    void clean() {
        long now = System.currentTimeMillis();
        counts.values().removeIf(c -> now - c[0] > window);
    }
}
