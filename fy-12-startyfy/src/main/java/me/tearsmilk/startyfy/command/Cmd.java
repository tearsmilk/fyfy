package me.tearsmilk.startyfy.command;

import me.tearsmilk.startyfy.module.Module;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionDefault;

import java.util.Collection;
import java.util.Collections;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * One command of a module. Made with Module.command(name, aliases...).perm(...).run(...). Its description for /starty help
 * is the text "help.NAME", its usage line "usage.NAME" (without the slash; {label} = what the player typed).
 */
public final class Cmd {

    public final Module module;
    public final String name;
    public final String[] aliases;
    String permission;
    PermissionDefault byDefault = PermissionDefault.OP;
    BiConsumer<CommandSender, String[]> any;
    BiConsumer<Player, String[]> player;
    BiFunction<CommandSender, String[], Collection<String>> complete = (s, a) -> Collections.emptyList();
    int min;
    /** Taken from another plugin that has the same word, as if it were in "take" of commands.yml. */
    boolean take;

    public Cmd(Module module, String name, String... aliases) {
        this.module = module;
        this.name = name;
        this.aliases = aliases;
        this.permission = "startyfy." + name;
    }

    /** Everybody may use it unless a permission plugin forbids it. Without this call: operators only. */
    public Cmd everyone() {
        byDefault = PermissionDefault.TRUE;
        return this;
    }

    /** Instead of "startyfy.NAME". */
    public Cmd perm(String permission) {
        this.permission = permission;
        return this;
    }

    /** With fewer words the usage line is shown. */
    public Cmd min(int words) {
        min = words;
        return this;
    }

    /** The words are taken from other plugins too (a menu with override: true). */
    public Cmd take() {
        take = true;
        return this;
    }

    /** On the thread of the sender. */
    public Cmd run(BiConsumer<CommandSender, String[]> code) {
        any = code;
        return this;
    }

    /** The same for a command the console cannot use. */
    public Cmd player(BiConsumer<Player, String[]> code) {
        player = code;
        return this;
    }

    /** Words for the last argument; they are filtered by what is already typed. null = names of the players online. */
    public Cmd complete(BiFunction<CommandSender, String[], Collection<String>> words) {
        complete = words;
        return this;
    }

    public String permission() {
        return permission;
    }
}
