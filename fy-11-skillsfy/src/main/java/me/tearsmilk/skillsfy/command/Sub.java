package me.tearsmilk.skillsfy.command;

import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

/** One word after a command. The help line is taken from the messages: "help.skills.NAME" or "help.skillsfy.NAME". */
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

    /** false while the thing is switched off in the config: then the word does not exist. */
    public boolean shown() {
        return true;
    }
}
