package me.tearsmilk.startyfy.api;

import java.util.UUID;

/**
 * The money of the server as /balance shows it, see {@link StartyApi#money()}: the economy the owner has chosen in
 * config.yml, usually the built-in one. For plugins on a server without Vault. Every method may be called from any thread
 * and works for players who are away.
 */
public interface MoneyApi {

    /** Whether there is an economy that works. */
    boolean available();

    /** NaN when it cannot be asked. */
    double balance(UUID player);

    /**
     * All or nothing.
     *
     * @param reason what it was for
     * @return false when he has not enough or it could not be done; then nothing has changed
     */
    boolean take(UUID player, double amount, String reason);

    /** @return false when it could not be done; then nothing has changed */
    boolean give(UUID player, double amount, String reason);

    /** True when the money has no fractions. */
    boolean whole();
}
