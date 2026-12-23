package me.tearsmilk.bowfy.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/** Before a shot is paid for. A cancelled shot costs nothing. */
public final class BowShootEvent extends BowEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final double draw;
    private double power;

    public BowShootEvent(Player player, String mode, double draw, double power) {
        super(player, mode);
        this.draw = draw;
        this.power = power;
    }

    /** How far the bow was drawn, 0..1. */
    public double getDraw() {
        return draw;
    }

    /** Multiplier of all damage of this shot. */
    public double getPower() {
        return power;
    }

    public void setPower(double power) {
        this.power = Math.max(0D, power);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
