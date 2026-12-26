package me.tearsmilk.minesfy.hook;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.mine.Cuboid;
import me.tearsmilk.minesfy.mine.Mine;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.logging.Level;

/** Creates and removes the WorldGuard region of a mine. Its flags can then be changed with /rg as usual. */
public final class WorldGuardHook {

    private final MinesFyPlugin plugin;

    public WorldGuardHook(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    public static String regionId(Mine m) {
        return "mine_" + m.id;
    }

    private Object manager(World world) throws ReflectiveOperationException {
        Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
        Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
        Object container = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform")
                .getMethod("getRegionContainer").invoke(platform);
        Object weWorld = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class).invoke(null, world);
        return Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer")
                .getMethod("get", Class.forName("com.sk89q.worldedit.world.World")).invoke(container, weWorld);
    }

    private static Object vector(int x, int y, int z) throws ReflectiveOperationException {
        return Class.forName("com.sk89q.worldedit.math.BlockVector3").getMethod("at", int.class, int.class, int.class).invoke(null, x, y, z);
    }

    /** Move the region to the new borders and keep its flags, members and owners. */
    public void move(Mine m, World oldWorld, Runnable change) {
        Object old = null;
        try {
            Object manager = available() && oldWorld != null ? manager(oldWorld) : null;
            if (manager != null) {
                old = manager.getClass().getMethod("getRegion", String.class).invoke(manager, regionId(m));
                manager.getClass().getMethod("removeRegion", String.class).invoke(manager, regionId(m));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not move the WorldGuard region of mine " + m.id, e);
        }
        change.run();
        create(m, old);
    }

    /** @return false when WorldGuard is missing or refused */
    public boolean create(Mine m) {
        return create(m, null);
    }

    private boolean create(Mine m, Object copyOf) {
        World world = m.world();
        if (!available() || world == null) {
            return false;
        }
        try {
            Object manager = manager(world);
            Class<?> regionType = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion");
            Class<?> flagType = Class.forName("com.sk89q.worldguard.protection.flags.Flag");
            Class<?> flags = Class.forName("com.sk89q.worldguard.protection.flags.Flags");
            Class<?> vec = Class.forName("com.sk89q.worldedit.math.BlockVector3");
            if (manager == null || manager.getClass().getMethod("getRegion", String.class).invoke(manager, regionId(m)) != null) {
                m.ownsRegion = false; // an admin has made it: use it, but never delete it
                return manager != null;
            }
            Cuboid b = m.box;
            Object region = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion")
                    .getConstructor(String.class, vec, vec)
                    .newInstance(regionId(m), vector(b.minX, b.minY, b.minZ), vector(b.maxX, b.maxY, b.maxZ));
            regionType.getMethod("setPriority", int.class).invoke(region, plugin.getConfig().getInt("region.worldguard-priority", 50));
            Method setFlag = regionType.getMethod("setFlag", flagType, Object.class);
            Class<?> state = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag$State");
            if (copyOf != null) {
                regionType.getMethod("copyFrom", regionType).invoke(region, copyOf);
            } else {
                setFlag.invoke(region, flags.getField("BLOCK_BREAK").get(null), state.getField("ALLOW").get(null));
                setFlag.invoke(region, flags.getField("BLOCK_PLACE").get(null), state.getField("DENY").get(null));
            }
            manager.getClass().getMethod("addRegion", regionType).invoke(manager, region);
            if (copyOf == null) {
                m.ownsRegion = true;
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not create the WorldGuard region of mine " + m.id, e);
            return false;
        }
    }

    public void remove(Mine m) {
        World world = m.world();
        if (!available() || world == null || !m.ownsRegion) {
            return;
        }
        m.ownsRegion = false;
        try {
            Object manager = manager(world);
            if (manager != null) {
                manager.getClass().getMethod("removeRegion", String.class).invoke(manager, regionId(m));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not remove the WorldGuard region of mine " + m.id, e);
        }
    }
}
