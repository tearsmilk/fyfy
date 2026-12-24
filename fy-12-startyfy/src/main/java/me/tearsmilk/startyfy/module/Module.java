package me.tearsmilk.startyfy.module;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;

/**
 * A part of the plugin with a switch and a file of its own: modules/ID.yml, lang/LANGUAGE/ID.yml, menus/ID.yml (if it has one).
 * All methods are called on the main (global) thread. It may be switched on and off while the server runs: what was
 * registered with {@link #listen}, {@link #every} and {@link #command} is undone by itself.
 */
public abstract class Module {

    public enum State { ON, OFF, ASIDE, UNABLE, FAILED }

    public final String id;
    protected final StartyFyPlugin plugin;
    /** Plugins that do the same job. */
    final String[] rivals;
    volatile State state = State.OFF;
    /** The rival for ASIDE, the reason for UNABLE. */
    volatile String why = "";
    private volatile YamlConfiguration conf = new YamlConfiguration();
    private final List<Listener> listeners = new ArrayList<>();
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Cmd> commands = new ArrayList<>();
    private final List<String> identityParts = new ArrayList<>();

    protected Module(StartyFyPlugin plugin, String id, String... rivals) {
        this.plugin = plugin;
        this.id = id;
        this.rivals = rivals;
    }

    /** Why this server cannot have the module (a key of the texts, "ID.unable-..."), or null. Asked before {@link #enable}. */
    protected String unable() {
        return null;
    }

    /** Another plugin that does this job and is not known by its name, or null. */
    protected org.bukkit.plugin.Plugin other() {
        return null;
    }

    /** Listeners, commands, timers, data. {@link #reload} was called already. */
    protected abstract void enable();

    /** Read the settings from {@link #conf()} into fields. Before enable() and on /starty reload. Mistakes of the owner go to problems. */
    protected void reload(Problems problems) {}

    /** Give everything back: entities, blocks, open files. Called also when enable() failed half way. */
    protected void disable() {}

    public final boolean on() {
        return state == State.ON;
    }

    public final State state() {
        return state;
    }

    public final String why() {
        return why;
    }

    /** modules/ID.yml; keys missing there come from the bundled file. Use getX(path) without a default. Any thread. */
    public final YamlConfiguration conf() {
        return conf;
    }

    protected final void listen(Listener listener) {
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    /** Data that belongs to a UUID follows the player when he gets the one of his licence. Call it in {@link #enable} when the data is loaded. */
    protected final void identity(String data, me.tearsmilk.startyfy.identity.Identities.Part part) {
        plugin.identities().add(data, part);
        identityParts.add(data);
    }

    /** On the global thread every so many ticks. */
    protected final void every(long ticks, Runnable task) {
        timers.add(plugin.sched().globalTimer(task, ticks));
    }

    protected final Cmd command(String name, String... aliases) {
        Cmd c = new Cmd(this, name, aliases);
        commands.add(c);
        return c;
    }

    final void readConf() {
        conf = plugin.settings("modules/" + id + ".yml");
    }

    final void start() {
        enable();
        commands.forEach(plugin.commands()::add);
    }

    final void stop() {
        listeners.forEach(HandlerList::unregisterAll);
        listeners.clear();
        identityParts.forEach(plugin.identities()::remove);
        identityParts.clear();
        timers.forEach(Runnable::run);
        timers.clear();
        commands.forEach(plugin.commands()::remove);
        commands.clear();
        try {
            disable();
        } catch (RuntimeException | LinkageError e) {
            plugin.trouble("Switching off " + id, e);
        }
    }
}
