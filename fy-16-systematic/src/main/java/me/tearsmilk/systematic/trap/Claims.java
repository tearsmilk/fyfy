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

    /** Whether he stands in a claim of StartyFy that is not his: he is neither an owner nor a member. False without StartyFy. */
    @SuppressWarnings("unchecked")
    static boolean foreign(Player p, Location at) {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            return false;
        }
        try {
            Object claim = Class.forName("me.tearsmilk.startyfy" + ".api.ClaimsApi", true, owner.getClass().getClassLoader()).getMethod("getClaim", Location.class).invoke(null, at);
            if (claim == null) {
                return false;
            }
            java.util.Set<java.util.UUID> owners = (java.util.Set<java.util.UUID>) claim.getClass().getMethod("getOwners").invoke(claim);
            java.util.Set<java.util.UUID> members = (java.util.Set<java.util.UUID>) claim.getClass().getMethod("getMembers").invoke(claim);
            return owners != null && !owners.isEmpty() && !owners.contains(p.getUniqueId()) && (members == null || !members.contains(p.getUniqueId()));
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            return false;
        }
    }
}
