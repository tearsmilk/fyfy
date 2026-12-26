package me.tearsmilk.startyfy.util;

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
    private Method entityTimer;
    private Method owned;
    private Method globalDelayed;
    private Object regions;
    private Method regionDelayed;
    private Method regionTimer;
    private Method ownedEntity;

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
                regionTimer = r.getMethod("runAtFixedRate", Plugin.class, Location.class, Consumer.class, long.class, long.class);
                ownedEntity = Bukkit.class.getMethod("isOwnedByCurrentRegion", Entity.class);
                entityScheduler = Entity.class.getMethod("getScheduler");
                entityRun = e.getMethod("run", Plugin.class, Consumer.class, Runnable.class);
                entityDelayed = e.getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
                entityTimer = e.getMethod("runAtFixedRate", Plugin.class, Consumer.class, Runnable.class, long.class, long.class);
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

    /** Whether this entity may be touched on the current thread. */
    public boolean owns(Entity entity) {
        if (!folia) {
            return Bukkit.isPrimaryThread();
        }
        try {
            return (Boolean) ownedEntity.invoke(null, entity);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** At once when the current thread owns the entity, otherwise on its own thread. */
    public void with(Entity entity, Runnable task) {
        if (owns(entity)) {
            task.run();
        } else {
            entity(entity, task);
        }
    }

    /** Every tick on the thread that owns the place, until the returned task is cancelled. */
    public Runnable regionTimer(Location at, Runnable task) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return () -> { };
        }
        if (!folia) {
            org.bukkit.scheduler.BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, task, 1L, 1L);
            return t::cancel;
        }
        Object t = call(regionTimer, regions, plugin, at, wrap(task), 1L, 1L);
        return () -> stop(t);
    }

    public void global(Runnable task) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return;
        }
        if (folia) {
            call(globalRun, global, plugin, wrap(task));
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public void globalLater(Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return;
        }
        long delay = Math.max(1L, delayTicks);
        if (folia) {
            call(globalDelayed, global, plugin, wrap(task), delay);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delay);
        }
    }

    /** Run on the thread that owns the blocks at this location, on the next tick or later. */
    public void regionLater(Location at, Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return;
        }
        long delay = Math.max(1L, delayTicks);
        if (folia) {
            call(regionDelayed, regions, plugin, at, wrap(task), delay);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delay);
        }
    }

    /** @return stops the timer */
    public Runnable globalTimer(Runnable task, long periodTicks) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return () -> { };
        }
        if (!folia) {
            org.bukkit.scheduler.BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, task, periodTicks, periodTicks);
            return t::cancel;
        }
        Object t = call(globalTimer, global, plugin, wrap(task), periodTicks, periodTicks);
        return () -> stop(t);
    }

    /** On the thread of the entity, until stopped or the entity is gone. @return stops the timer */
    public Runnable entityTimer(Entity entity, Runnable task, long periodTicks) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        if (!folia) {
            org.bukkit.scheduler.BukkitTask[] t = new org.bukkit.scheduler.BukkitTask[1];
            t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (entity.isValid() || entity instanceof org.bukkit.entity.Player && ((org.bukkit.entity.Player) entity).isOnline()) {
                    task.run();
                } else {
                    t[0].cancel();
                }
            }, periodTicks, periodTicks);
            return () -> t[0].cancel();
        }
        Object t = call(entityTimer, call(entityScheduler, entity), plugin, wrap(task), null, periodTicks, periodTicks);
        return () -> stop(t);
    }

    private void stop(Object task) {
        if (task == null) {
            return;
        }
        try {
            Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask").getMethod("cancel").invoke(task);
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.WARNING, "A task could not be stopped", e);
        }
    }

    public void entity(Entity entity, Runnable task) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return;
        }
        if (folia) {
            call(entityRun, call(entityScheduler, entity), plugin, wrap(task), null);
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public void entityLater(Entity entity, Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) { // while it is being disabled nothing can be scheduled
            return;
        }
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
