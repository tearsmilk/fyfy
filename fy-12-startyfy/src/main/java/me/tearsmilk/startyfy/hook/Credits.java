package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The credits of the plugin Systematic, by reflection: nothing of it is needed to build or run StartyFy. Its API answers at
 * once on any thread, for players who are away too. Without Systematic it is "0".
 */
public final class Credits {

    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.systematic" + ".api.Systematic";
    static final String EVENT = "me.tearsmilk.systematic" + ".api.CreditsChangeEvent";
    static final String NAME = "Systematic";

    private static volatile Object plugin;
    private static volatile Method balance;

    private Credits() {}

    /** Whole credits as text; "0" without Systematic or credits in it. */
    public static String value(UUID id) {
        Plugin p = Bukkit.getPluginManager().getPlugin(NAME);
        if (id == null || p == null || !p.isEnabled()) {
            return "0";
        }
        try {
            Method m = balance;
            if (m == null || plugin != p) { // loaded again by a plugin manager
                m = Class.forName(API, true, p.getClass().getClassLoader()).getMethod("credits", UUID.class);
                balance = m;
                plugin = p;
            }
            return String.valueOf(m.invoke(null, id));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return "0"; // a Systematic without credits
        }
    }

    /** Calls back with the player whose credits have changed; also for everybody here when Systematic is switched on later. */
    public static void listen(Plugin owner, Listener listener, Consumer<UUID> changed) {
        Bukkit.getPluginManager().registerEvent(org.bukkit.event.server.PluginEnableEvent.class, listener, EventPriority.MONITOR, (l, e) -> {
            if (e instanceof org.bukkit.event.server.PluginEnableEvent && NAME.equals(((org.bukkit.event.server.PluginEnableEvent) e).getPlugin().getName())) {
                hook(owner, listener, changed);
                Bukkit.getOnlinePlayers().forEach(p -> changed.accept(p.getUniqueId()));
            }
        }, owner);
        hook(owner, listener, changed);
    }

    private static void hook(Plugin owner, Listener listener, Consumer<UUID> changed) {
        Plugin p = Bukkit.getPluginManager().getPlugin(NAME);
        if (p == null) {
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            Class<? extends Event> type = (Class<? extends Event>) Class.forName(EVENT, true, p.getClass().getClassLoader());
            Method who = type.getMethod("getPlayer");
            Bukkit.getPluginManager().registerEvent(type, listener, EventPriority.MONITOR, (l, e) -> {
                if (type.isInstance(e)) {
                    try {
                        Object id = who.invoke(e);
                        if (id instanceof UUID) {
                            changed.accept((UUID) id);
                        }
                    } catch (ReflectiveOperationException ignored) {
                        // a Systematic we do not know
                    }
                }
            }, owner);
        } catch (ClassNotFoundException e) {
            // a Systematic from before the credits
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            owner.getLogger().warning("Systematic is here, but its credits cannot be followed: " + e);
        }
    }
}
