package me.tearsmilk.volcanofy.hook;

import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.logging.Level;
import java.util.logging.Logger;

/** Asks WorldGuard whether a box touches any region. Reflection only: WorldGuard is optional. */
public final class WorldGuardHook {

    private final Logger logger;
    private boolean warned;

    public WorldGuardHook(Logger logger) {
        this.logger = logger;
    }

    public boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    private static Object vector(int x, int y, int z) throws ReflectiveOperationException {
        return Class.forName("com.sk89q.worldedit.math.BlockVector3").getMethod("at", int.class, int.class, int.class).invoke(null, x, y, z);
    }

    /** The global region does not count. When WorldGuard cannot be asked the place is treated as taken. */
    public boolean touchesRegion(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (!available()) {
            return false;
        }
        try {
            Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            Object container = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform")
                    .getMethod("getRegionContainer").invoke(platform);
            Object weWorld = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class).invoke(null, world);
            Object manager = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer")
                    .getMethod("get", Class.forName("com.sk89q.worldedit.world.World")).invoke(container, weWorld);
            if (manager == null) {
                return false; // regions are switched off in this world
            }
            Class<?> vector = Class.forName("com.sk89q.worldedit.math.BlockVector3");
            Object box = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion")
                    .getConstructor(String.class, boolean.class, vector, vector)
                    .newInstance("volcanofy_probe", true, vector(minX, minY, minZ), vector(maxX, maxY, maxZ));
            Object found = Class.forName("com.sk89q.worldguard.protection.managers.RegionManager")
                    .getMethod("getApplicableRegions", Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion"))
                    .invoke(manager, box);
            return (Integer) Class.forName("com.sk89q.worldguard.protection.ApplicableRegionSet").getMethod("size").invoke(found) > 0;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!warned) {
                warned = true;
                logger.log(Level.WARNING, "WorldGuard could not be asked about regions, such places are skipped", e);
            }
            return true;
        }
    }
}
