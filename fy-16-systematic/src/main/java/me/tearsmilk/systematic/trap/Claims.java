package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/** The claims of StartyFy, by reflection: without it everything is free land. */
final class Claims {

    private Claims() {}

    /** Whether he may build here; true without StartyFy or with an older one. */
    static boolean canBuild(Player p, Location at) {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            return true;
        }
        try {
            Method m = Class.forName("me.tearsmilk.startyfy" + ".api.ClaimsApi", true, owner.getClass().getClassLoader()).getMethod("canBuild", Player.class, Location.class);
            return (Boolean) m.invoke(null, p, at);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            return true;
        }
    }
}
