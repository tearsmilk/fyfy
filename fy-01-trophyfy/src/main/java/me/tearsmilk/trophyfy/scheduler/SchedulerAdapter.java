package me.tearsmilk.trophyfy.scheduler;

import org.bukkit.Location;
import org.bukkit.entity.Entity;

/**
 * Abstraction over Bukkit's global scheduler and Folia's regionised schedulers,
 * so the rest of the plugin never has to care which server it runs on.
 */
public interface SchedulerAdapter {

    /** Run once on the global/main thread as soon as possible. */
    void runGlobal(Runnable task);

    /** Run once on the global/main thread after a delay (in ticks). */
    void runGlobalLater(Runnable task, long delayTicks);

    /** Run a repeating task on the global/main thread. */
    TrophyTask runGlobalTimer(Runnable task, long delayTicks, long periodTicks);

    /**
     * Run a task that touches the given entity on the thread that owns it.
     * On Bukkit this is the main thread; on Folia it is the entity's region.
     */
    void runAtEntity(Entity entity, Runnable task);

    /** Like {@link #runAtEntity(Entity, Runnable)}; {@code gone} runs instead when the entity is not in the world any more. */
    void runAtEntity(Entity entity, Runnable task, Runnable gone);

    /** Run a task that touches blocks or entities around a location on the thread that owns it. */
    void runAtLocation(Location location, Runnable task);

    /** @return true when running on a Folia (regionised) server. */
    boolean isFolia();

    /** Cancel every task this plugin scheduled (called on disable). */
    void shutdown();
}
