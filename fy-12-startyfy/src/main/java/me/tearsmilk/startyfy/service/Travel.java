package me.tearsmilk.startyfy.service;

import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Sends a player somewhere with everything the owner has set up: waiting without moving, combat, safe spot, /back. */
public interface Travel {

    /**
     * Waits, teleports and tells the player about it. On the thread of the player.
     * @param arrived on the thread of the player after a successful teleport, or null
     */
    void go(Player player, Location to, Runnable arrived);

    /** The same, with a last question before it: before is asked at the moment of leaving, false = he stays. What it took is given back by failed. */
    default void go(Player player, Location to, java.util.function.BooleanSupplier before, Runnable failed, Runnable arrived) {
        if (before.getAsBoolean()) {
            go(player, to, arrived);
        }
    }

    /** Where /back leads after a teleport that another plugin has made. Any thread. */
    default void remember(Player player, Location from) { }

    /** Seconds until he may leave a fight, 0 = he is in none. */
    default long fighting(Player player) {
        return 0;
    }
}
