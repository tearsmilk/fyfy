package me.tearsmilk.trophyfy.economy;

import org.bukkit.entity.Player;

/**
 * A pluggable payout backend. Implementations are reached by reflection where
 * they wrap another plugin, so TrophyFy never hard-depends on any of them.
 *
 * <p>{@link #deposit(Player, double)} is always called on the correct thread
 * (main on Bukkit, the player's region on Folia) by the economy service.
 */
public interface EconomyProvider {

    /** Stable id used in config and logs, e.g. "vault". */
    String id();

    /** Whether this backend can be used on the current server right now. */
    boolean isAvailable();

    /** Pay the player. Amount meaning depends on the backend (money/points/xp). */
    void deposit(Player player, double amount);

    /** Does this backend expose readable balances (built-in economy only)? */
    default boolean supportsBalance() {
        return false;
    }

    /** Current balance, or -1 if unsupported. */
    default double balance(Player player) {
        return -1D;
    }

    /** Label shown after amounts; overridden by the service for money. */
    default String label() {
        return "";
    }
}
