package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Follows an event of another plugin that has getPlayer() (a UUID or an entity), by reflection. Each event class is
 * followed once per listener, also when the plugin is switched on after StartyFy. Undo with HandlerList.unregisterAll(listener).
 */
final class Follow {

    /** Event classes already followed, per listener. */
    private static final Map<Listener, Set<Class<?>>> HOOKED = Collections.synchronizedMap(new WeakHashMap<>());

    private Follow() {}

    /**
     * @param changed one player has changed (any thread the plugin says it)
     * @param everyone the plugin was switched on after us: everybody here may look different now (called once, not per player)
     * @param what for the warning; null = a plugin without that event is quietly not followed
     */
    static void listen(Plugin owner, Listener listener, String plugin, String event, String what, Consumer<UUID> changed, Runnable everyone) {
        Bukkit.getPluginManager().registerEvent(PluginEnableEvent.class, listener, EventPriority.MONITOR, (l, e) -> {
            if (e instanceof PluginEnableEvent && plugin.equals(((PluginEnableEvent) e).getPlugin().getName())) {
                hook(owner, listener, plugin, event, what, changed);
                everyone.run();
            }
        }, owner);
        hook(owner, listener, plugin, event, what, changed);
    }

    private static void hook(Plugin owner, Listener listener, String plugin, String event, String what, Consumer<UUID> changed) {
        Plugin p = Bukkit.getPluginManager().getPlugin(plugin);
        if (p == null) {
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            Class<? extends Event> type = (Class<? extends Event>) Class.forName(event, true, p.getClass().getClassLoader());
            synchronized (HOOKED) {
                if (!HOOKED.computeIfAbsent(listener, x -> new HashSet<>()).add(type)) {
                    return; // already followed: once at our start, once more when it was switched on
                }
            }
            Method who = type.getMethod("getPlayer");
            Bukkit.getPluginManager().registerEvent(type, listener, EventPriority.MONITOR, (l, e) -> {
                if (type.isInstance(e)) {
                    try {
                        Object id = who.invoke(e);
                        if (id instanceof UUID) {
                            changed.accept((UUID) id);
                        } else if (id instanceof org.bukkit.entity.Entity) {
                            changed.accept(((org.bukkit.entity.Entity) id).getUniqueId());
                        }
                    } catch (ReflectiveOperationException ignored) {
                        // a version we do not know
                    }
                }
            }, owner);
        } catch (ClassNotFoundException e) {
            if (what != null) {
                owner.getLogger().warning(plugin + " is here, but its " + what + " cannot be followed: " + e);
            } // else an older version without it: the tab is refreshed often anyway
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            owner.getLogger().warning(plugin + " is here, but its " + (what == null ? event : what) + " cannot be followed: " + e);
        }
    }
}
