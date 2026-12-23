package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.event.Volcano;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Somebody has won the heart of a volcano. On the thread of the volcano. */
public final class VolcanoHeartEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano volcano;
    private final UUID player;
    private final String playerName;

    public VolcanoHeartEvent(Volcano volcano, UUID player, String playerName) {
        this.volcano = volcano;
        this.player = player;
        this.playerName = playerName;
    }

    public Volcano getVolcano() {
        return volcano;
    }

    public UUID getPlayerId() {
        return player;
    }

    public String getPlayerName() {
        return playerName;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
