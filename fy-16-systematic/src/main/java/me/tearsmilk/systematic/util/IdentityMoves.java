package me.tearsmilk.systematic.util;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/**
 * StartyFy gives a player the id of his licence, or the old one back: what this plugin keeps under the old id goes with him.
 * Without StartyFy this does nothing. The same class is in every plugin of the family.
 */
public final class IdentityMoves implements Listener {

    /** Moves everything, also on the disk. Called again for a move that is done: nothing under the old id changes nothing. */
    public interface Move {
        /** @return what was moved, for the log; see {@link #what}, empty when there was nothing */
        CompletableFuture<String> move(UUID from, UUID to) throws Exception;
    }

    private static final String OWNER = "StartyFy";
    private static final String API = "me.tearsmilk.startyfy.api.";
    /** All plugins together have 8 seconds. What takes longer still goes on. */
    private static final long WAIT_SECONDS = 4L;

    private final Plugin plugin;
    private final Move move;
    private Class<?> event;
    private volatile Method previous;
    private volatile Method current;

    private IdentityMoves(Plugin plugin, Move move) {
        this.plugin = plugin;
        this.move = move;
    }

    /** Before the other listeners of the plugin: on a join they must find the data in its place. */
    public static void start(Plugin plugin, Move move) {
        IdentityMoves moves = new IdentityMoves(plugin, move);
        Bukkit.getPluginManager().registerEvents(moves, plugin);
        moves.connect();
    }

    /** @param parts a word and whether something of that kind was moved, and so on */
    public static String what(Object... parts) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i += 2) {
            if (Boolean.TRUE.equals(parts[i + 1])) {
                out.append(out.length() == 0 ? "" : ", ").append(parts[i]);
            }
        }
        return out.toString();
    }

    private synchronized void connect() {
        Plugin owner = Bukkit.getPluginManager().getPlugin(OWNER);
        if (owner == null) {
            return;
        }
        try {
            ClassLoader loader = owner.getClass().getClassLoader();
            Class<?> type = Class.forName(API + "PlayerIdentityMoveEvent", true, loader);
            if (type == event) {
                return;
            }
            Method name = type.getMethod("getName");
            Method from = type.getMethod("getFrom");
            Method to = type.getMethod("getTo");
            Class<?> api = Class.forName(API + "StartyApi", true, loader);
            Method before = api.getMethod("previous", UUID.class);
            Method now = api.getMethod("current", UUID.class);
            Bukkit.getPluginManager().registerEvent(type.asSubclass(Event.class), this, EventPriority.NORMAL, (listener, e) -> {
                if (type.isInstance(e)) {
                    try {
                        run(String.valueOf(name.invoke(e)), (UUID) from.invoke(e), (UUID) to.invoke(e), true);
                    } catch (ReflectiveOperationException x) {
                        plugin.getLogger().log(Level.SEVERE, "Could not ask " + OWNER + " who has a new id", x);
                    }
                }
            }, plugin);
            current = now;
            previous = before;
            event = type;
        } catch (ReflectiveOperationException | LinkageError e) {
            // an older one without this
        }
    }

    @EventHandler
    public void onEnable(PluginEnableEvent e) {
        if (e.getPlugin().getName().equals(OWNER)) {
            connect();
        }
    }

    /** This plugin may have been away when he got the new id. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Method ask = previous;
        if (ask == null) {
            return;
        }
        UUID now = e.getPlayer().getUniqueId();
        try {
            UUID from = (UUID) ask.invoke(null, now);
            if (from != null && now.equals(current.invoke(null, from))) { // a licence that was given back may belong to somebody else by now
                run(e.getPlayer().getName(), from, now, false);
            }
        } catch (InvocationTargetException x) {
            plugin.getLogger().log(Level.FINE, OWNER + " is switched off", x);
        } catch (IllegalAccessException x) {
            plugin.getLogger().log(Level.SEVERE, "Could not ask " + OWNER + " for the old id of a player", x);
        }
    }

    private void run(String name, UUID from, UUID to, boolean wait) {
        if (from == null || to == null || from.equals(to)) {
            return;
        }
        try {
            CompletableFuture<String> all = move.move(from, to).whenComplete((moved, error) -> {
                if (error != null) {
                    failed(name, from, to, error);
                } else if (!moved.isEmpty()) {
                    plugin.getLogger().info(name + " has the id " + to + " now (before: " + from + "), moved: " + moved);
                }
            });
            if (wait) { // he is let in when this returns
                all.exceptionally(error -> "").get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
        } catch (TimeoutException e) {
            plugin.getLogger().warning("The data of " + name + " is still moving to his new id, the disk is slow");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            failed(name, from, to, e);
        }
    }

    private void failed(String name, UUID from, UUID to, Throwable error) {
        plugin.getLogger().log(Level.SEVERE, "The data of " + name + " could not move from the id " + from + " to " + to
                + ". It stays where it is, the next join tries again", error);
    }
}
