package me.tearsmilk.startyfy.service;

import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Claims of players as other modules need them. On the thread that owns the place. */
public interface Lands {

    /** Whether the player may change blocks here (owner, member, free land, admin bypass). */
    boolean mayBuild(Player player, Location at);

    /** Whether he may come here (flag entry); asked before a teleport. */
    boolean mayEnter(Player player, Location at);
}
