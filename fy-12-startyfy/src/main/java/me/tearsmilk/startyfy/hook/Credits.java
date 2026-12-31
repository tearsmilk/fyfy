package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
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

    /** The Credits object of Systematic, or null while it is not here, not on or not ready. */
    private static Object service() throws ReflectiveOperationException {
        Plugin p = Bukkit.getPluginManager().getPlugin(NAME);
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Object c = Class.forName(API, true, p.getClass().getClassLoader()).getMethod("credits").invoke(null);
        Class<?> type = Class.forName("me.tearsmilk.systematic" + ".api.Credits", true, p.getClass().getClassLoader());
        return c != null && (Boolean) type.getMethod("isReady").invoke(c) ? c : null;
    }

    /** Whether credits can be given and taken now. */
    public static boolean ready() {
        try {
            return service() != null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    /**
     * Gives or takes (all or nothing) through Systematic, which writes it into its own journal first. Any thread.
     * @return the new balance, or -1 when it did not happen (not enough, Systematic is not here or not ready)
     */
    public static long change(UUID id, String name, long amount, String reason, boolean give) {
        try {
            Object c = service();
            if (c == null || amount < 1) {
                return -1;
            }
            Plugin p = Bukkit.getPluginManager().getPlugin(NAME);
            Class<?> type = Class.forName("me.tearsmilk.systematic" + ".api.Credits", true, p.getClass().getClassLoader());
            Method m = type.getMethod(give ? "give" : "take", UUID.class, String.class, long.class, String.class);
            return ((Number) m.invoke(c, id, name, amount, reason)).longValue();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return -1;
        }
    }

    /** Calls back with the player whose credits have changed; once for everybody when Systematic is switched on later. */
    public static void listen(Plugin owner, Listener listener, Consumer<UUID> changed, Runnable everyone) {
        Follow.listen(owner, listener, NAME, EVENT, null, changed, everyone);
    }
}
