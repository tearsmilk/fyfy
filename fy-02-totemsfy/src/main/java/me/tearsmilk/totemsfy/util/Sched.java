package me.tearsmilk.totemsfy.util;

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
                entityScheduler = Entity.class.getMethod("getScheduler");
                entityRun = e.getMethod("run", Plugin.class, Consumer.class, Runnable.class);
                entityDelayed = e.getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
                owned = Bukkit.class.getMethod("isOwnedByCurrentRegion", Location.class);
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
