package me.tearsmilk.systematic.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Tasks of the main thread. */
public final class Sched {

    private final Plugin plugin;

    public Sched(Plugin plugin) {
        this.plugin = plugin;
    }

    public void globalLater(Runnable task, long ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
    }

    public void globalTimer(Runnable task, long ticks) {
        Bukkit.getScheduler().runTaskTimer(plugin, task, ticks, ticks);
    }

    public void entity(Player player, Runnable task) {
        entityLater(player, task, 1);
    }

    /** Only when he is still here. */
    public void entityLater(Player player, Runnable task, long ticks) {
        globalLater(() -> {
            if (player.isOnline()) {
                task.run();
            }
        }, ticks);
    }
}
