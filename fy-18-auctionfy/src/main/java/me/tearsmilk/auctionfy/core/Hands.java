package me.tearsmilk.auctionfy.core;

import java.util.UUID;

/** The inventories of the players who are here. Main thread. */
public interface Hands {

    /** What was in his hand and waits in his file until the auction has it. */
    record Limbo(String nonce, byte[] item, int amount) {}

    /** Something that is the same as long as he stays in the game; null when he is not here. */
    Object session(UUID who);

    /** The number in his file, see {@link Store}. */
    long number(UUID who);

    void number(UUID who, long number);

    /** Null when there is nothing. */
    Limbo limbo(UUID who);

    /** What is in his hand goes out of the inventory and into the file, in one moment. */
    Limbo toLimbo(UUID who, String nonce);

    void clearLimbo(UUID who);

    /** Whether this server can make a thing of it. Another one with another version of the game or with other plugins may have put it up. */
    boolean readable(byte[] item);

    /** Not when it cannot be read either. */
    boolean fits(UUID who, byte[] item, int amount);

    /** What does not fit lies at his feet. */
    void add(UUID who, byte[] item, int amount);

    /** @return how many there were */
    int remove(UUID who, byte[] item, int amount);
}
