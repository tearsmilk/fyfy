package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The clans plugin ClanFy, by reflection: nothing of it is needed to build or run StartyFy. Its API answers at once on any
 * thread, for players who are away too. Without ClanFy or without a clan every word is "".
 */
public final class Clans {

    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.clanfy" + ".api.ClanFyApi";
    static final String EVENT = "me.tearsmilk.clanfy" + ".api.ClanChangeEvent";
    static final String NAME = "ClanFy";
    /** {clan_WORD} : the word ClanFy has for it. */
    public static final List<String> WORDS = Arrays.asList("tag", "name", "level", "points", "treasury", "display");
    /** {clan_display} without a clan: a long dash. */
    static final String NO_CLAN = "\u2014";

    static final class Api {
        final Object plugin;
        final Method ready;
        final Method value;

        Api(Object plugin, ClassLoader loader) throws ReflectiveOperationException {
            this.plugin = plugin;
            Class<?> c = Class.forName(API, true, loader);
            ready = c.getMethod("isReady");
            value = c.getMethod("value", UUID.class, String.class);
        }
    }

    private static volatile Api api;

    private Clans() {}

    private static Api api() {
        Plugin p = Bukkit.getPluginManager().getPlugin(NAME);
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Api a = api;
        if (a == null || a.plugin != p) {
            try {
                a = new Api(p, p.getClass().getClassLoader());
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
            api = a;
        }
        try {
            return (Boolean) a.ready.invoke(null) ? a : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** One of {@link #WORDS} (or another word ClanFy knows); "" without ClanFy, without a clan or for a word it does not know. */
    public static String value(UUID id, String word) {
        if ("display".equals(word)) {
            String name = value(id, "name");
            return name.isEmpty() ? NO_CLAN : name;
        }
        Api a = id == null ? null : api();
        if (a == null) {
            return "";
        }
        try {
            Object v = a.value.invoke(null, id, word);
            return v == null ? "" : v.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /** clan_tag, value, clan_name, value, ... for texts. */
    public static String[] values(UUID id) {
        String[] out = new String[WORDS.size() * 2];
        for (int i = 0; i < WORDS.size(); i++) {
            out[2 * i] = "clan_" + WORDS.get(i);
            out[2 * i + 1] = value(id, WORDS.get(i));
        }
        return out;
    }

    /** Calls back with the player whose clan has changed; also for everybody here when ClanFy is switched on later. */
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
                        // a ClanFy we do not know
                    }
                }
            }, owner);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            owner.getLogger().warning("ClanFy is here, but its clan changes cannot be followed: " + e);
        }
    }
}
