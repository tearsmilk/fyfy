package me.tearsmilk.skillsfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player is about to get XP by playing. On the thread of the player. */
public final class XpGainEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String skill;
    private final String reason;
    private double amount;
    private boolean cancelled;

    public XpGainEvent(Player player, String skill, String reason, double amount) {
        super(player);
        this.skill = skill;
        this.reason = reason;
        this.amount = amount;
    }

    /** Id of the skill in skills.yml. */
    public String getSkill() {
        return skill;
    }

    /** "break", "kill", ... or what another plugin said. */
    public String getReason() {
        return reason;
    }

    /** With all multipliers. */
    public double getAmount() {
        return amount;
    }

    public void setAmount(double amount) {
        this.amount = amount;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
