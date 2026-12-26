package me.tearsmilk.trophyfy.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** Classic single-threaded Bukkit scheduler (Spigot, Paper, Purpur). */
public final class BukkitSchedulerAdapter implements SchedulerAdapter {

    private final Plugin plugin;

    public BukkitSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runGlobal(Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public void runGlobalLater(Runnable task, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
    }

    @Override
    public TrophyTask runGlobalTimer(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask bukkitTask = Bukkit.getScheduler()
                .runTaskTimer(plugin, task, Math.max(1L, delayTicks), Math.max(1L, periodTicks));
        return bukkitTask::cancel;
    }

    @Override
    public void runAtEntity(Entity entity, Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public void runAtEntity(Entity entity, Runnable task, Runnable gone) {
        Bukkit.getScheduler().runTask(plugin, () -> (entity.isValid() ? task : gone).run());
    }

    @Override
    public void runAtLocation(Location location, Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public boolean isFolia() {
        return false;
    }

    @Override
    public void shutdown() {
        Bukkit.getScheduler().cancelTasks(plugin);
    }
}
