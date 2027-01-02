package me.tearsmilk.bowfy.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/** The player is switching the bow to another mode; getMode() is the new one. */
public final class BowModeSwitchEvent extends BowEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String previous;

    public BowModeSwitchEvent(Player player, String previous, String mode) {
        super(player, mode);
        this.previous = previous;
    }

    public String getPreviousMode() {
        return previous;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
