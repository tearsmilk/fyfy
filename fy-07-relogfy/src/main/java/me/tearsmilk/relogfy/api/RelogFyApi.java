package me.tearsmilk.relogfy.api;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Public API. Get it with {@link #get()} after RelogFy has been enabled.
 * Reading is safe from any thread. On Folia call tag and untag from any region,
 * the plugin moves to the right one itself.
 */
public interface RelogFyApi {

    /** @return the API, or null when RelogFy is not enabled */
    static RelogFyApi get() {
        return Bukkit.getServicesManager().load(RelogFyApi.class);
    }

    boolean isTagged(UUID player);

    /** Whole seconds left, 0 when the player is not in combat. */
    int getSecondsLeft(UUID player);

    /** The last opponent, or null (no combat, or combat with a mob). */
    UUID getOpponent(UUID player);

    /** Name of the last opponent, or null. */
    String getOpponentName(UUID player);

    /** Cause of the last hit, or null when the player is not in combat. */
    TagCause getCause(UUID player);

    /**
     * Put one player in combat; the opponent is not tagged.
     *
     * @param opponent may be null
     * @param seconds  0 or less: the player's usual time
     */
    void tag(Player player, Player opponent, int seconds);

    void untag(Player player);

    int getKills(UUID player);

    int getDeaths(UUID player);

    int getCombatLogs(UUID player);
}
