package me.tearsmilk.startyfy.api;

import java.util.UUID;

/**
 * The second currency, see {@link StartyApi#rubies()}. Whole numbers. Every method may be called from any thread, works
 * for players who are away and does not wait for the disk. While the module is off everybody has nothing and nothing can
 * be given or taken.
 */
public interface RubiesApi {

    /** Whether the module is on. */
    boolean available();

    long get(UUID player);

    boolean has(UUID player, long amount);

    /**
     * All or nothing.
     *
     * @param reason what it was for, it is written into the journal
     * @return false when he has not enough; then nothing has changed
     */
    boolean take(UUID player, long amount, String reason);

    /** @return false when it could not be written down; then nothing has changed */
    boolean give(UUID player, long amount, String reason);
}
