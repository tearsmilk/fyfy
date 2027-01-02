package me.tearsmilk.systematic.combat;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.util.UUID;

/** Other plugins of the set, when they are there, by reflection: the combat mode of RelogFy, clans of ClanFy, pvp in claims of StartyFy. */
final class Soft {

    private Soft() {}

    private static Class<?> type(String plugin, String name) throws ClassNotFoundException {
        Plugin p = Bukkit.getPluginManager().getPlugin(plugin);
        if (p == null || !p.isEnabled()) {
            throw new ClassNotFoundException(plugin + " is not there");
        }
        return Class.forName(name, true, p.getClass().getClassLoader());
    }

    /** Puts him in combat with the opponent (RelogFy); nothing without it. @param seconds 0 = his usual time */
    static void tag(Player player, Player opponent, int seconds) {
        try {
            Class<?> api = type("RelogFy", "me.tearsmilk.relogfy" + ".api.RelogFyApi");
            RegisteredServiceProvider<?> r = Bukkit.getServicesManager().getRegistration(api);
            if (r != null) {
                api.getMethod("tag", Player.class, Player.class, int.class).invoke(r.getProvider(), player, opponent, seconds);
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            // an older one, or none
        }
    }

    /** Whether both are in one clan (ClanFy). */
    static boolean sameClan(UUID a, UUID b) {
        try {
            Method m = type("ClanFy", "me.tearsmilk.clanfy" + ".api.ClanFyApi").getMethod("together", UUID.class, UUID.class);
            return (Boolean) m.invoke(null, a, b);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    /** Whether the claim of StartyFy there lets players fight (flag pvp); true without one. */
    static boolean pvp(Player who, Location at) {
        try {
            Method m = type("StartyFy", "me.tearsmilk.startyfy" + ".api.ClaimsApi").getMethod("can", Player.class, Location.class, String.class);
            return (Boolean) m.invoke(null, who, at, "pvp");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return true;
        }
    }
}
