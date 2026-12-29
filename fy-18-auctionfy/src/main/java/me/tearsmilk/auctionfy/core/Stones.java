package me.tearsmilk.auctionfy.core;

import java.util.UUID;

/** The physical currency of Systematic. It never goes through our hands. Main thread. */
public interface Stones {

    boolean ready();

    int room(UUID who);

    /** Out of his inventory. @return 0 when he has fewer */
    long hold(UUID who, int amount);

    void release(long hold);

    /** Into the store of the auction. */
    boolean store(long hold);

    boolean confirmed(long hold);

    /** Once for a key. */
    boolean deliver(String key, UUID who, String name, int amount);

    /** Out of the store and out of the world. Once for a key. */
    boolean discard(String key, int amount);
}
