package me.tearsmilk.eventyfy.command;

import me.tearsmilk.eventyfy.event.EventType;
import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

/** One word after /event. The help line is taken from the messages: "help.NAME". */
public abstract class Sub {

    public final String name;
    public final String permission;

    protected Sub(String name, String permission) {
        this.name = name;
        this.permission = permission;
    }

    /** On the thread of the sender. @param args what follows the name */
    public abstract void run(CommandSender sender, String[] args);

    /** @param event the one the command itself names: /volcano, /tree; null after /event */
    public void run(CommandSender sender, String[] args, EventType event) {
        run(sender, args);
    }

    /** @param event see {@link #run(CommandSender, String[], EventType)} */
    public List<String> complete(CommandSender sender, String[] args, EventType event) {
        return complete(sender, args);
    }

    /** Words for the last argument; they are filtered by what is already typed. */
    public List<String> complete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }
}
