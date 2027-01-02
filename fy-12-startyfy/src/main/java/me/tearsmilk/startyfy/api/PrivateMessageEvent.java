package me.tearsmilk.startyfy.api;

import org.bukkit.command.CommandSender;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Somebody writes with /msg or /reply. Cancelled = it does not arrive (tell the writer why). */
public final class PrivateMessageEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final CommandSender from;
    private final CommandSender to;
    private String text;
    private boolean cancelled;

    public PrivateMessageEvent(CommandSender from, CommandSender to, String text) {
        super(!org.bukkit.Bukkit.isPrimaryThread());
        this.from = from;
        this.to = to;
        this.text = text;
    }

    public CommandSender getSender() {
        return from;
    }

    public CommandSender getReceiver() {
        return to;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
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
