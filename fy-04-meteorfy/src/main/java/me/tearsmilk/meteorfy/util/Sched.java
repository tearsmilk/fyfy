package me.tearsmilk.meteorfy.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * One scheduler facade for Bukkit and Folia. Folia methods do not exist in the
 * 1.16.5 API we compile against, so they are resolved by reflection.
 */
public final class Sched {

    private final Plugin plugin;
    private final boolean folia;
    /** Files and long calculations, one after another. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MeteorFy worker");
        t.setDaemon(true);
        return t;
    });

    private Object global;
    private Method globalRun;
    private Method globalTimer;
    private Method entityScheduler;
    private Method entityRun;
    private Method entityDelayed;
    private Method owned;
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

    /** Run a step every tick on the thread that owns this location, until it returns false. */
    public void steps(Location at, BooleanSupplier step) {
        regionLater(at, () -> {
            if (step.getAsBoolean()) {
                steps(at, step);
            }
        }, 1L);
    }

    /** Not on a server thread: nothing of the world may be touched there. The order is kept. */
    public void async(Runnable task) {
        worker.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.SEVERE, "A background task failed", e);
            }
        });
    }

    /** On disable: files that still wait are written first. */
    public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Files were not written in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
