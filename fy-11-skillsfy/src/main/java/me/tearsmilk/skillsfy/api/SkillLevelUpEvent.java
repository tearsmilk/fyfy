package me.tearsmilk.skillsfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player has reached a new level and it is saved. On the thread of the player. */
public final class SkillLevelUpEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String skill;
    private final int from;
    private final int to;

    public SkillLevelUpEvent(Player player, String skill, int from, int to) {
        super(player);
        this.skill = skill;
        this.from = from;
        this.to = to;
    }

    public String getSkill() {
        return skill;
    }

    public int getOldLevel() {
        return from;
    }

    public int getNewLevel() {
        return to;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
