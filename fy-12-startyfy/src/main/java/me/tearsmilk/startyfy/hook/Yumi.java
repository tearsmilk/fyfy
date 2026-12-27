package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The groups plugin Yumi, by reflection: nothing of it is needed to build or run StartyFy. Every method of its API
 * answers at once on any thread, so this does too.
 */
public final class Yumi {

    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.yumi" + ".api.YumiApi";
    static final String EVENT = "me.tearsmilk.yumi" + ".api.GroupChangeEvent";
    static final String DEFAULT = "default";

    static final class Api {
        final Object plugin;
        final Method ready;
        final Method group;
        final Method display;
        final Method prefix;
        final Method suffix;
        final Method weight;
        final Method all;

        Api(Object plugin, ClassLoader loader) throws ReflectiveOperationException {
            this.plugin = plugin;
            Class<?> c = Class.forName(API, true, loader);
            ready = c.getMethod("isReady");
            group = c.getMethod("primaryGroup", UUID.class);
            display = c.getMethod("display", String.class);
            prefix = c.getMethod("prefix", UUID.class);
            suffix = c.getMethod("suffix", UUID.class);
            weight = c.getMethod("weight", String.class);
            all = c.getMethod("allGroups");
        }
    }

    private static volatile Api api;

    private Yumi() {}

    /** Null while Yumi is not here or not on. */
    private static Api api() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Yumi");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Api a = api;
        if (a == null || a.plugin != p) { // loaded again by a plugin manager
            try {
                a = new Api(p, p.getClass().getClassLoader());
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
            api = a;
        }
        return ready(a) ? a : null;
    }

    static boolean ready(Api a) {
        try {
            return (Boolean) a.ready.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public static boolean here() {
        return api() != null;
    }

    /** What Yumi knows of him; null when Yumi is not here, or he is in "default" and it gives him nothing to show. */
    static Ranks of(UUID id) {
        return read(api(), id);
    }

    static Ranks read(Api a, UUID id) {
        if (a == null) {
            return null;
        }
        try {
            String group = (String) a.group.invoke(null, id);
            String prefix = (String) a.prefix.invoke(null, id);
            String suffix = (String) a.suffix.invoke(null, id);
            if ((group == null || group.equals(DEFAULT)) && empty(prefix) && empty(suffix)) {
                return null;
            }
            String g = group == null ? DEFAULT : group;
            return new Ranks(g, (String) a.display.invoke(null, g), prefix, suffix, (Integer) a.weight.invoke(null, g), Ranks.Source.YUMI);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static boolean empty(String s) {
        return s == null || s.isEmpty();
    }

    /** Ids of all groups, the highest first; empty while Yumi is not here. */
    public static List<String> groups() {
        return groups(api());
    }

    static List<String> groups(Api a) {
        if (a == null) {
            return Collections.emptyList();
        }
        try {
            @SuppressWarnings("unchecked")
            List<String> all = (List<String>) a.all.invoke(null);
            return all == null ? Collections.<String>emptyList() : all;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    /**
     * Calls back with the UUID of the player whenever his groups change, on whatever thread Yumi says it; also when Yumi
     * is switched on later. Undo with {@link HandlerList#unregisterAll(Listener)} on the given listener.
     */
    public static void listen(Plugin owner, Listener listener, Consumer<UUID> changed) {
        Bukkit.getPluginManager().registerEvent(org.bukkit.event.server.PluginEnableEvent.class, listener, EventPriority.MONITOR, (l, e) -> {
            if (e instanceof org.bukkit.event.server.PluginEnableEvent && "Yumi".equals(((org.bukkit.event.server.PluginEnableEvent) e).getPlugin().getName())) {
                hook(owner, listener, changed);
                Bukkit.getOnlinePlayers().forEach(p -> changed.accept(p.getUniqueId()));
            }
        }, owner);
        hook(owner, listener, changed);
    }

    private static void hook(Plugin owner, Listener listener, Consumer<UUID> changed) {
        Plugin p = Bukkit.getPluginManager().getPlugin("Yumi");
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
                        // a Yumi we do not know
                    }
                }
            }, owner);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            owner.getLogger().warning("Yumi is here, but its group changes cannot be followed: " + e);
        }
    }
}
