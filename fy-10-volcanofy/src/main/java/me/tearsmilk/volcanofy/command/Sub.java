package me.tearsmilk.volcanofy.command;

import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

/** One word after /volcano. The help line is taken from the messages: "help.NAME". */
public abstract class Sub {

    public final String name;
    public final String permission;

    protected Sub(String name, String permission) {
        this.name = name;
        this.permission = permission;
    }

    /** On the thread of the sender. @param args what follows the name */
    public abstract void run(CommandSender sender, String[] args);

    /** Words for the last argument; they are filtered by what is already typed. */
    public List<String> complete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }
}
