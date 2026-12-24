package me.tearsmilk.buyerfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Asks WorldGuard which regions are at a place. Reflection only: WorldGuard is optional. */
public final class WorldGuardHook {

    private final Logger logger;
    private boolean warned;

    public WorldGuardHook(Logger logger) {
        this.logger = logger;
    }

    /** Names in lower case; empty when there are none or WorldGuard cannot be asked. */
    public Set<String> regions(Location at) {
        Set<String> out = new HashSet<>();
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            return out;
        }
        try {
            Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            Object container = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform").getMethod("getRegionContainer").invoke(platform);
            Object world = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class).invoke(null, at.getWorld());
            Object manager = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer")
                    .getMethod("get", Class.forName("com.sk89q.worldedit.world.World")).invoke(container, world);
            if (manager != null) {
                Class<?> vector = Class.forName("com.sk89q.worldedit.math.BlockVector3");
                Object point = vector.getMethod("at", int.class, int.class, int.class).invoke(null, at.getBlockX(), at.getBlockY(), at.getBlockZ());
                Object found = Class.forName("com.sk89q.worldguard.protection.managers.RegionManager").getMethod("getApplicableRegions", vector).invoke(manager, point);
                for (Object region : (Iterable<?>) found) {
                    out.add(String.valueOf(Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion").getMethod("getId").invoke(region)).toLowerCase(Locale.ROOT));
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!warned) {
                warned = true;
                logger.log(Level.WARNING, "WorldGuard could not be asked about regions, nobody can sell where the config wants one", e);
            }
        }
        return out;
    }
}
