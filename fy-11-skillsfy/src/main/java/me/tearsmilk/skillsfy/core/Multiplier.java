package me.tearsmilk.skillsfy.core;

import org.bukkit.entity.Player;

/** Makes XP more or less: boosters, permissions, perks. Add it with plugin.engine().multiply(...). On the thread of the player, must be fast. */
public interface Multiplier {

    /** 1 = nothing changes. */
    double of(Player player, String skillId);
}
