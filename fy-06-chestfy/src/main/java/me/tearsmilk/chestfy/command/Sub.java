package me.tearsmilk.chestfy.command;

import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

/** One subcommand of /cfy. Register it in {@link ChestCommand}. */
interface Sub {

    /** The permission needed to run and to see it, or null. */
    String permission();

    /** @param args without the name of the subcommand */
    void run(CommandSender sender, String[] args);

    /** Suggestions for the last argument; the command filters them by what is typed. Null = online players. */
    default List<String> complete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }
}
