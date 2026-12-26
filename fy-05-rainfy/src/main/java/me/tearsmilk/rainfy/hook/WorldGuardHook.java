package me.tearsmilk.rainfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;

/** Reads WorldGuard 7 regions by reflection. Safe from any thread. */
public final class WorldGuardHook {

    private static Object container;
    private static Method adapt;
    private static Method get;
    private static Method region;
    private static Method regions;
    private static Method contains;

    private WorldGuardHook() {}

    public static boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    private static synchronized boolean init() throws ReflectiveOperationException {
        if (container == null) {
            Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            adapt = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class);
            get = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer")
                    .getMethod("get", Class.forName("com.sk89q.worldedit.world.World"));
            Class<?> manager = Class.forName("com.sk89q.worldguard.protection.managers.RegionManager");
            region = manager.getMethod("getRegion", String.class);
            regions = manager.getMethod("getRegions");
            contains = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion")
                    .getMethod("contains", int.class, int.class, int.class);
            container = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform")
                    .getMethod("getRegionContainer").invoke(platform);
        }
        return true;
    }

    private static Object manager(World world) throws ReflectiveOperationException {
        return init() ? get.invoke(container, adapt.invoke(null, world)) : null;
    }

    /** Whether the region exists in this world and contains the block. */
    public static boolean contains(String id, Location at) {
        if (!available() || at.getWorld() == null) {
            return false;
        }
        try {
            Object manager = manager(at.getWorld());
            Object found = manager == null ? null : region.invoke(manager, id);
            // __global__ has no shape and covers the whole world
            return found != null && (id.equals("__global__")
                    || (Boolean) contains.invoke(found, at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    public static boolean exists(String id, World world) {
        return ids(world).contains(id.toLowerCase(java.util.Locale.ROOT));
    }

    @SuppressWarnings("unchecked")
    public static Collection<String> ids(World world) {
        if (!available()) {
            return Collections.emptySet();
        }
        try {
            Object manager = manager(world);
            return manager == null ? Collections.<String>emptySet() : (Set<String>) ((java.util.Map<String, ?>) regions.invoke(manager)).keySet();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return Collections.emptySet();
        }
    }
}
