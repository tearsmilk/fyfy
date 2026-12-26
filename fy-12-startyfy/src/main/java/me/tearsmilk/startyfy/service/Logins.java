package me.tearsmilk.startyfy.service;

import org.bukkit.entity.Player;

/** Asked by every module before it lets a player do something. */
public interface Logins {

    /** False while he has not typed his password yet: he must not see, hear or do anything. Any thread. */
    boolean passed(Player player);
}
