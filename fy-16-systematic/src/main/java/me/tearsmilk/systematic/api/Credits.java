package me.tearsmilk.systematic.api;

import java.util.UUID;

/**
 * Credits: whole numbers per player, also for players who are away. Every change is written down before it counts, so a
 * crash never loses or doubles one. Any thread. After each change a {@link CreditsChangeEvent} follows on the main thread.
 */
public interface Credits {

    boolean isReady();

    /** 0 for somebody who has none, or while the plugin is off. */
    long balance(UUID player);

    /**
     * @param name   his name, for the journal; may be null
     * @param reason what for, for the journal
     * @return the new balance, or -1 when it did not work (off, a number below 1, the disk)
     */
    long give(UUID player, String name, long amount, String reason);

    /** All or nothing. @return the new balance, or -1 when he has fewer or it did not work; then nothing has changed */
    long take(UUID player, String name, long amount, String reason);
}
