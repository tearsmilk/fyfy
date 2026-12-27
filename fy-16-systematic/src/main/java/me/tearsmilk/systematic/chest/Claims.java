package me.tearsmilk.systematic.chest;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/** The claims of StartyFy, by reflection. */
final class Claims {

    /** Corners included. */
    record Box(String name, int[] min, int[] max) {}

    private Claims() {}

    /** Null on free land and without StartyFy. */
    static Box at(Location at) {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            return null;
        }
        try {
            Object claim = Class.forName("me.tearsmilk.startyfy" + ".api.ClaimsApi", true, owner.getClass().getClassLoader()).getMethod("getClaim", Location.class).invoke(null, at);
            if (claim == null) {
                return null;
            }
            Class<?> type = claim.getClass();
            return new Box((String) type.getMethod("getName").invoke(claim), (int[]) type.getMethod("getMin").invoke(claim), (int[]) type.getMethod("getMax").invoke(claim));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null; // an older one
        }
    }
}
