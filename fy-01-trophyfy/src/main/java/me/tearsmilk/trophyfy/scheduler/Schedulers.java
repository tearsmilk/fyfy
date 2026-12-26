package me.tearsmilk.trophyfy.scheduler;

import org.bukkit.plugin.Plugin;

/** Factory that picks the right {@link SchedulerAdapter} for the running server. */
public final class Schedulers {

    private Schedulers() {}

    public static boolean foliaPresent() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public static SchedulerAdapter create(Plugin plugin) {
        // FoliaSchedulerAdapter is only loaded when Folia is present, so its
        // Folia-only reflective calls are never linked on a regular server.
        return foliaPresent()
                ? new FoliaSchedulerAdapter(plugin)
                : new BukkitSchedulerAdapter(plugin);
    }
}
