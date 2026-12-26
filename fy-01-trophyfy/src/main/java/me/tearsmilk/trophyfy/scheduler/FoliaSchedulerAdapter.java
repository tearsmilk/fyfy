package me.tearsmilk.trophyfy.scheduler;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Folia (regionised) scheduler support via reflection.
 * <p>
 * This class is only instantiated when Folia is detected, so the Folia-only
 * methods it resolves always exist at that point. We compile against the
 * Spigot 1.16.5 API (which has none of these methods), hence reflection.
 */
public final class FoliaSchedulerAdapter implements SchedulerAdapter {

    private final Plugin plugin;

    private Object globalScheduler;
    private Method globalRun;          // run(Plugin, Consumer)
    private Method globalRunDelayed;   // runDelayed(Plugin, Consumer, long)
    private Method globalRunAtFixedRate; // runAtFixedRate(Plugin, Consumer, long, long)

    private Method entityGetScheduler; // Entity#getScheduler()
    private Method entityRun;          // run(Plugin, Consumer, Runnable)

    private Object regionScheduler;
    private Method regionExecute;      // execute(Plugin, Location, Runnable)
    private Method taskCancel;         // ScheduledTask#cancel()

    private final List<Object> tracked = new CopyOnWriteArrayList<>();
    private boolean ready;

    public FoliaSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
        try {
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit");
            Class<?> entity = Class.forName("org.bukkit.entity.Entity");
            Class<?> globalSched = Class.forName(
                    "io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler");
            Class<?> entitySched = Class.forName(
                    "io.papermc.paper.threadedregions.scheduler.EntityScheduler");
            Class<?> scheduledTask = Class.forName(
                    "io.papermc.paper.threadedregions.scheduler.ScheduledTask");

            this.globalScheduler = bukkit.getMethod("getGlobalRegionScheduler").invoke(null);
            this.globalRun = globalSched.getMethod("run", Plugin.class, Consumer.class);
            this.globalRunDelayed = globalSched.getMethod(
                    "runDelayed", Plugin.class, Consumer.class, long.class);
            this.globalRunAtFixedRate = globalSched.getMethod(
                    "runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);

            this.regionScheduler = bukkit.getMethod("getRegionScheduler").invoke(null);
            this.regionExecute = Class.forName("io.papermc.paper.threadedregions.scheduler.RegionScheduler")
                    .getMethod("execute", Plugin.class, Location.class, Runnable.class);
            this.entityGetScheduler = entity.getMethod("getScheduler");
            this.entityRun = entitySched.getMethod(
                    "run", Plugin.class, Consumer.class, Runnable.class);

            this.taskCancel = scheduledTask.getMethod("cancel");
            this.ready = true;
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE,
                    "Failed to initialise Folia scheduler bridge; tasks may not run.", t);
            this.ready = false;
        }
    }

    private Consumer<Object> wrap(Runnable task) {
        return ignored -> task.run();
    }

    @Override
    public void runGlobal(Runnable task) {
        if (!ready) return;
        try {
            globalRun.invoke(globalScheduler, plugin, wrap(task));
        } catch (ReflectiveOperationException e) {
            warn(e);
        }
    }

    @Override
    public void runGlobalLater(Runnable task, long delayTicks) {
        if (!ready) return;
        try {
            globalRunDelayed.invoke(globalScheduler, plugin, wrap(task), Math.max(1L, delayTicks));
        } catch (ReflectiveOperationException e) {
            warn(e);
        }
    }

    @Override
    public TrophyTask runGlobalTimer(Runnable task, long delayTicks, long periodTicks) {
        if (!ready) return () -> {};
        try {
            Object scheduled = globalRunAtFixedRate.invoke(globalScheduler, plugin, wrap(task),
                    Math.max(1L, delayTicks), Math.max(1L, periodTicks));
            if (scheduled != null) {
                tracked.add(scheduled);
            }
            return () -> cancelTask(scheduled);
        } catch (ReflectiveOperationException e) {
            warn(e);
            return () -> {};
        }
    }

    @Override
    public void runAtEntity(Entity entity, Runnable task) {
        runAtEntity(entity, task, null);
    }

    @Override
    public void runAtEntity(Entity entity, Runnable task, Runnable gone) {
        if (!ready) return;
        try {
            Object scheduler = entityGetScheduler.invoke(entity);
            // With a null retired-callback the task of a removed entity is simply dropped.
            if (entityRun.invoke(scheduler, plugin, wrap(task), gone) == null && gone != null) {
                gone.run();
            }
        } catch (ReflectiveOperationException e) {
            warn(e);
        }
    }

    @Override
    public void runAtLocation(Location location, Runnable task) {
        if (!ready) return;
        try {
            regionExecute.invoke(regionScheduler, plugin, location, task);
        } catch (ReflectiveOperationException e) {
            warn(e);
        }
    }

    @Override
    public boolean isFolia() {
        return true;
    }

    @Override
    public void shutdown() {
        for (Object task : tracked) {
            cancelTask(task);
        }
        tracked.clear();
    }

    private void cancelTask(Object scheduled) {
        if (scheduled == null || taskCancel == null) return;
        try {
            taskCancel.invoke(scheduled);
            tracked.remove(scheduled);
        } catch (ReflectiveOperationException ignored) {
            // already cancelled or server shutting down
        }
    }

    private void warn(Throwable t) {
        plugin.getLogger().log(Level.WARNING, "Folia scheduler call failed.", t);
    }

    @SuppressWarnings("unused")
    private List<Object> trackedView() {
        return Collections.unmodifiableList(tracked);
    }
}
