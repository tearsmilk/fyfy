package me.tearsmilk.relogfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Answers questions about WorldGuard 7 regions; without WorldGuard no place is special. Safe from any thread. */
public final class Zones {

    private final Logger log;
    private volatile boolean ready;
    private volatile boolean reported;
    private Object container;
    private Method createQuery;
    private Method adapt;
    private Method queryState;
    private Method applicable;
    private Method regionId;
    private Object pvpFlags;
    private Object deny;
    private Method testBuild;
    private Object stranger;
    private Method adaptWorld;
    private Method manager;
    private Method inBox;
    private Method corner;
    private Constructor<?> box;

    public Zones(Logger log) {
        this.log = log;
    }

    /** Call when all plugins are enabled. */
    public void connect() {
        ready = false;
        reported = false;
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            return;
        }
        try {
            Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            container = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform")
                    .getMethod("getRegionContainer").invoke(platform);
            createQuery = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer").getMethod("createQuery");
            Class<?> location = Class.forName("com.sk89q.worldedit.util.Location");
            adapt = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", Location.class);
            Class<?> flag = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag");
            pvpFlags = Array.newInstance(flag, 1);
            Array.set(pvpFlags, 0, Class.forName("com.sk89q.worldguard.protection.flags.Flags").getField("PVP").get(null));
            deny = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag$State").getField("DENY").get(null);
            Class<?> query = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery");
            Class<?> associable = Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable");
            queryState = query.getMethod("queryState", location, associable, pvpFlags.getClass());
            testBuild = query.getMethod("testBuild", location, associable, pvpFlags.getClass());
            Class<?> association = Class.forName("com.sk89q.worldguard.domains.Association");
            stranger = Class.forName("com.sk89q.worldguard.protection.association.Associables")
                    .getMethod("constant", association).invoke(null, association.getField("NON_MEMBER").get(null));
            applicable = query.getMethod("getApplicableRegions", location);
            regionId = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion").getMethod("getId");
            Class<?> weWorld = Class.forName("com.sk89q.worldedit.world.World");
            Class<?> vector = Class.forName("com.sk89q.worldedit.math.BlockVector3");
            Class<?> region = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion");
            adaptWorld = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class);
            manager = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer").getMethod("get", weWorld);
            inBox = Class.forName("com.sk89q.worldguard.protection.managers.RegionManager").getMethod("getApplicableRegions", region);
            corner = vector.getMethod("at", int.class, int.class, int.class);
            box = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion").getConstructor(String.class, vector, vector);
            ready = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            log.log(Level.WARNING, "This WorldGuard is not supported, regions are ignored", e);
        }
    }

    public boolean available() {
        return ready;
    }

    /**
     * Whether nobody from outside can hit a player here. Besides "pvp deny" these are all
     * private regions: WorldGuard lets only their members fight unless pvp is allowed.
     */
    public boolean closedToStrangers(Location at) {
        World world = at.getWorld();
        if (!ready || world == null) {
            return false;
        }
        try {
            return Boolean.FALSE.equals(testBuild.invoke(createQuery.invoke(container), adapt.invoke(null, at), stranger, pvpFlags));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return false;
        }
    }

    /** Whether the pvp flag is set to deny here. */
    public boolean noPvp(Location at) {
        World world = at.getWorld();
        if (!ready || world == null) {
            return false;
        }
        try {
            return deny.equals(queryState.invoke(createQuery.invoke(container), adapt.invoke(null, at), null, pvpFlags));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return false;
        }
    }

    /** Whether any region touches this box. One cheap question instead of hundreds, for places without regions. */
    public boolean near(World world, int x, int y, int z, int radius, int below, int above) {
        if (!ready) {
            return false;
        }
        try {
            Object regions = manager.invoke(container, adaptWorld.invoke(null, world));
            return regions != null && ((Iterable<?>) inBox.invoke(regions, box.newInstance("relogfy",
                    corner.invoke(null, x - radius, y - below, z - radius),
                    corner.invoke(null, x + radius, y + above, z + radius)))).iterator().hasNext();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return true;
        }
    }

    /** Whether the place is in one of the regions with these (lower case) names. */
    public boolean inside(Location at, Set<String> names) {
        if (!ready || names.isEmpty() || at.getWorld() == null) {
            return false;
        }
        try {
            for (Object region : (Iterable<?>) applicable.invoke(createQuery.invoke(container), adapt.invoke(null, at))) {
                if (names.contains(String.valueOf(regionId.invoke(region)).toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
        }
        return false;
    }

    /** One bad answer must not open every safe zone until the next reload. */
    private void fail(Throwable e) {
        if (!reported) {
            reported = true;
            log.log(Level.WARNING, "WorldGuard did not answer about a region, it is ignored while this goes on", e);
        }
    }
}
