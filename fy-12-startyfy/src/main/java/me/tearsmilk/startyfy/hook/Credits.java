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

    /** Calls back with the player whose credits have changed; once for everybody when Systematic is switched on later. */
    public static void listen(Plugin owner, Listener listener, Consumer<UUID> changed, Runnable everyone) {
        Follow.listen(owner, listener, NAME, EVENT, null, changed, everyone);
    }
}
