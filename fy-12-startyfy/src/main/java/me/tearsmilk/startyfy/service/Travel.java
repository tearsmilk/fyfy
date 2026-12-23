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
}
