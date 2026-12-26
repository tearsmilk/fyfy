package me.tearsmilk.rainfy.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * One scheduler facade for Bukkit and Folia. Folia methods do not exist in the
 * 1.16.5 API we compile against, so they are resolved by reflection.
 */
public final class Sched {

    private final Plugin plugin;
    private final boolean folia;

    private Object global;
    private Method globalRun;
    private Method globalTimer;
    private Method entityScheduler;
    private Method entityRun;
    private Method entityDelayed;
    private Method owned;
    private Method ownedEntity;
    private Method globalThread;
    private Method globalDelayed;
    private Object regions;
    private Method regionDelayed;

    public Sched(Plugin plugin) {
        this.plugin = plugin;
        boolean found;
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            found = true;
        } catch (ClassNotFoundException e) {
            found = false;
        }
        this.folia = found;
        if (folia) {
            try {
                String pkg = "io.papermc.paper.threadedregions.scheduler.";
                Class<?> g = Class.forName(pkg + "GlobalRegionScheduler");
                Class<?> e = Class.forName(pkg + "EntityScheduler");
                global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                globalRun = g.getMethod("run", Plugin.class, Consumer.class);
                globalTimer = g.getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);
                globalDelayed = g.getMethod("runDelayed", Plugin.class, Consumer.class, long.class);
                Class<?> r = Class.forName(pkg + "RegionScheduler");
                regions = Bukkit.class.getMethod("getRegionScheduler").invoke(null);
                regionDelayed = r.getMethod("runDelayed", Plugin.class, Location.class, Consumer.class, long.class);
                entityScheduler = Entity.class.getMethod("getScheduler");
                entityRun = e.getMethod("run", Plugin.class, Consumer.class, Runnable.class);
                entityDelayed = e.getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
                owned = Bukkit.class.getMethod("isOwnedByCurrentRegion", Location.class);
                ownedEntity = Bukkit.class.getMethod("isOwnedByCurrentRegion", Entity.class);
                globalThread = Bukkit.class.getMethod("isGlobalTickThread");
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Unsupported Folia build", ex);
            }
        }
    }

    public boolean isFolia() {
        return folia;
    }

    /** Whether blocks at this location may be read on the current thread. */
    public boolean owns(Location location) {
        if (!folia) {
            return true;
        }
        try {
            return (Boolean) owned.invoke(null, location);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    public void global(Runnable task) {
        if (folia) {
            call(globalRun, global, plugin, wrap(task));
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public void globalLater(Runnable task, long delayTicks) {
        long delay = Math.max(1L, delayTicks);
        if (folia) {
            call(globalDelayed, global, plugin, wrap(task), delay);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delay);
        }
    }

    /** Run on the thread that owns the blocks at this location, on the next tick or later. */
    public void regionLater(Location at, Runnable task, long delayTicks) {
        long delay = Math.max(1L, delayTicks);
        if (folia) {
            call(regionDelayed, regions, plugin, at, wrap(task), delay);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delay);
        }
    }

    public void globalTimer(Runnable task, long periodTicks) {
        if (folia) {
            call(globalTimer, global, plugin, wrap(task), periodTicks, periodTicks);
        } else {
            Bukkit.getScheduler().runTaskTimer(plugin, task, periodTicks, periodTicks);
        }
    }

    public void entity(Entity entity, Runnable task) {
        if (folia) {
            call(entityRun, call(entityScheduler, entity), plugin, wrap(task), null);
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public void entityLater(Entity entity, Runnable task, long delayTicks) {
        long delay = Math.max(1L, delayTicks);
        if (folia) {
            call(entityDelayed, call(entityScheduler, entity), plugin, wrap(task), null, delay);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delay);
        }
    }

    /**
     * Same as {@link #entityLater(Entity, Runnable, long)}, but on Folia tells when the entity is gone and the
     * task will never run. On Bukkit the task always runs: check {@code isValid()} in it.
     */
    public void entityLater(Entity entity, Runnable task, Runnable retired, long delayTicks) {
        if (folia) {
            Object handle = call(entityDelayed, call(entityScheduler, entity), plugin, wrap(task), retired, Math.max(1L, delayTicks));
            if (handle == null) {
                retired.run();
            }
        } else {
            entityLater(entity, task, delayTicks);
        }
    }

    /** Whether this entity may be touched on the current thread. */
    public boolean owns(Entity entity) {
        return folia ? test(ownedEntity, entity) : Bukkit.isPrimaryThread();
    }

    /** Run right now when the current thread may touch the entity, otherwise on its thread a tick later. */
    public void run(Entity entity, Runnable task) {
        if (owns(entity)) {
            task.run();
        } else {
            entity(entity, task);
        }
    }

    /** Run right now when the current thread may touch these blocks, otherwise on their thread a tick later. */
    public void run(Location at, Runnable task) {
        if (folia ? owns(at) : Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            regionLater(at, task, 1L);
        }
    }

    /** Run right now on the main (global) thread, otherwise there a tick later. */
    public void runGlobal(Runnable task) {
        if (folia ? test(globalThread) : Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            global(task);
        }
    }

    private static boolean test(Method method, Object... args) {
        try {
            return (Boolean) method.invoke(null, args);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static Consumer<Object> wrap(Runnable task) {
        return ignored -> task.run();
    }

    private Object call(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            plugin.getLogger().log(Level.WARNING, "Scheduler call failed", e.getCause());
        } catch (IllegalAccessException e) {
            plugin.getLogger().log(Level.WARNING, "Scheduler call failed", e);
        }
        return null;
    }
}
