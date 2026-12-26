package me.tearsmilk.eventyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Whether somebody owns land in a box: WorldGuard and other claim plugins, all by reflection. */
public final class Lands {

    private interface Asker {
        boolean owned(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException;
    }

    private final Logger logger;
    private final WorldGuardHook worldGuard;
    private final Map<String, Asker> others = new LinkedHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private volatile Object landsApi;

    public Lands(Logger logger) {
        this.logger = logger;
        worldGuard = new WorldGuardHook(logger);
        others.put("GriefPrevention", Lands::griefPrevention);
        others.put("Towny", Lands::towny);
        others.put("Lands", this::lands);
        others.put("Residence", Lands::residence);
        others.put("PlotSquared", Lands::plotSquared);
        others.put("StartyFy", Lands::startyFy);
    }

    /** Any thread that owns the box, or the global one. @return the name of the plugin whose land it is, or null. A plugin that cannot be asked counts as owner. */
    public String owner(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (worldGuard.touchesRegion(world, minX, minY, minZ, maxX, maxY, maxZ)) {
            return "WorldGuard";
        }
        for (Map.Entry<String, Asker> e : others.entrySet()) {
            if (!Bukkit.getPluginManager().isPluginEnabled(e.getKey())) {
                continue;
            }
            try {
                if (e.getValue().owned(world, minX, minY, minZ, maxX, maxY, maxZ)) {
                    return e.getKey();
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException x) {
                if (warned.add(e.getKey())) {
                    logger.log(Level.WARNING, e.getKey() + " could not be asked about land, such places are skipped",
                            x instanceof InvocationTargetException ? x.getCause() : x);
                }
                return e.getKey();
            }
        }
        return null;
    }

    private static Object call(Object target, String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Method m = target.getClass().getMethod(method, types);
        m.setAccessible(true); // the implementation of an interface may not be public
        return m.invoke(target, args);
    }

    /** Points of a box so close to each other that no square of 16 blocks between them is missed; both ends included. */
    private static int step(int at, int max) {
        return at < max ? Math.min(max, at + 8) : max + 1;
    }

    private static boolean griefPrevention(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Object plugin = Class.forName("me.ryanhamshire.GriefPrevention.GriefPrevention").getField("instance").get(null);
        Object store = plugin.getClass().getField("dataStore").get(plugin);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                Collection<?> claims = (Collection<?>) call(store, "getClaims", new Class<?>[] {int.class, int.class}, cx, cz);
                for (Object c : claims) {
                    Location a = (Location) call(c, "getLesserBoundaryCorner", new Class<?>[0]);
                    Location b = (Location) call(c, "getGreaterBoundaryCorner", new Class<?>[0]);
                    if (world.equals(a.getWorld()) && a.getBlockX() <= maxX && b.getBlockX() >= minX && a.getBlockZ() <= maxZ && b.getBlockZ() >= minZ) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean towny(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Object api = Class.forName("com.palmergames.bukkit.towny.TownyAPI").getMethod("getInstance").invoke(null);
        for (int x = minX; x <= maxX; x = step(x, maxX)) {
            for (int z = minZ; z <= maxZ; z = step(z, maxZ)) {
                if (!(Boolean) call(api, "isWilderness", new Class<?>[] {Location.class}, new Location(world, x, minY, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean lands(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Object api = landsApi;
        Class<?> type = Class.forName("me.angeschossen.lands.api.LandsIntegration");
        if (api == null) {
            api = type.getMethod("of", Plugin.class).invoke(null, Bukkit.getPluginManager().getPlugin("EventyFy"));
            landsApi = api;
        }
        Method land = type.getMethod("getLandByUnloadedChunk", World.class, int.class, int.class);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (land.invoke(api, world, cx, cz) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A residence may be small and may lie at any height, so the points are close to each other. */
    private static boolean residence(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Object plugin = Class.forName("com.bekvon.bukkit.residence.Residence").getMethod("getInstance").invoke(null);
        Object manager = call(plugin, "getResidenceManager", new Class<?>[0]);
        Method by = manager.getClass().getMethod("getByLoc", Location.class);
        for (int x = minX; x <= maxX; x = x < maxX ? Math.min(maxX, x + 4) : maxX + 1) {
            for (int z = minZ; z <= maxZ; z = z < maxZ ? Math.min(maxZ, z + 4) : maxZ + 1) {
                for (int y = minY; y <= maxY; y = step(y, maxY)) {
                    if (by.invoke(manager, new Location(world, x, y, z)) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean startyFy(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Class<?> api = Class.forName("me.tearsmilk.startyfy.api.ClaimsApi");
        Method box;
        try {
            box = api.getMethod("isClaimed", String.class, int.class, int.class, int.class, int.class, int.class, int.class);
        } catch (NoSuchMethodException e) {
            return startyFyPoints(api.getMethod("getClaim", Location.class), world, minX, minY, minZ, maxX, maxY, maxZ);
        }
        return (Boolean) box.invoke(null, world.getName(), minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * The first versions answer for single places only. Their smallest private block guards 11 x 21 x 11 blocks, the points are closer to
     * each other than that; what somebody has marked out by hand may be smaller and slip through.
     */
    private static boolean startyFyPoints(Method claim, World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
            throws ReflectiveOperationException {
        for (int x = minX; x <= maxX; x = x < maxX ? Math.min(maxX, x + 10) : maxX + 1) {
            for (int z = minZ; z <= maxZ; z = z < maxZ ? Math.min(maxZ, z + 10) : maxZ + 1) {
                for (int y = minY; y <= maxY; y = y < maxY ? Math.min(maxY, y + 16) : maxY + 1) {
                    if (claim.invoke(null, new Location(world, x, y, z)) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A world of plots is all roads and plots: no volcano there. */
    private static boolean plotSquared(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) throws ReflectiveOperationException {
        Object plugin = Class.forName("com.plotsquared.core.PlotSquared").getMethod("get").invoke(null);
        Object areas = call(plugin, "getPlotAreaManager", new Class<?>[0]);
        return (Boolean) call(areas, "hasPlotArea", new Class<?>[] {String.class}, world.getName());
    }
}
