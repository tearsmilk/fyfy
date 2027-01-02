package me.tearsmilk.skillsfy.core;

import me.tearsmilk.skillsfy.engine.Skill;
import org.bukkit.entity.Player;

/** Tells about progress of an online player, on his thread. Add it with plugin.engine().listen(...). */
public interface LevelListener {

    /** He got XP. @param amount after all multipliers. @param xp all the XP of the skill now */
    default void onXp(Player player, Skill skill, double amount, double xp) {}

    /** He reached a new level, and that is already on the disk. from is less than to; more than one level at once is possible. */
    default void onLevel(Player player, Skill skill, int from, int to) {}

    /** The limit of the hour is reached, he gets less from now on. Once an hour for a skill. */
    default void onLimit(Player player, Skill skill) {}
}
