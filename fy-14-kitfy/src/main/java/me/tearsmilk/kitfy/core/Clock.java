package me.tearsmilk.kitfy.core;

/** The only place that knows what time it is. -Dkitfy.clock-offset=MILLISECONDS moves it, for tests on a live server. */
public final class Clock {

    private static final long OFFSET = Long.getLong("kitfy.clock-offset", 0L);

    private Clock() {}

    public static long now() {
        return System.currentTimeMillis() + OFFSET;
    }
}
