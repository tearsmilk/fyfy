package me.tearsmilk.systematic.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** StartyFy asks for a password after the join. Until then it may be anybody who only uses the name. */
public final class Login {

    private Login() {}

    public static boolean passed(Player p) {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            return true;
        }
        try {
            return (Boolean) Class.forName("me.tearsmilk.startyfy" + ".api.StartyApi", true, owner.getClass().getClassLoader()).getMethod("isLoggedIn", Player.class).invoke(null, p);
        } catch (ReflectiveOperationException | LinkageError e) {
            return true; // an older one
        }
    }
}
