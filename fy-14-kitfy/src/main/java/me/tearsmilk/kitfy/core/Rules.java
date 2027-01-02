package me.tearsmilk.kitfy.core;

/** How often a kit may be claimed. */
public final class Rules {

    public final String kit;
    /** Milliseconds between two claims, 0 = none. */
    public final long cooldown;
    public final boolean once;
    /** At most so many claims within the period, 0 = no matter. */
    public final int limit;
    public final long period;

    public Rules(String kit, long cooldown, boolean once, int limit, long period) {
        this.kit = kit;
        this.cooldown = cooldown;
        this.once = once;
        this.limit = limit;
        this.period = period;
    }
}
