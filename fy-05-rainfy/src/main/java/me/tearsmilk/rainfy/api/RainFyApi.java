package me.tearsmilk.rainfy.api;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/**
 * Entry point for other plugins: {@code RainFyApi api = RainFyProvider.get();}
 * Everything registered is removed by itself when the owning plugin is disabled.
 * A rain file may name an action before the plugin that adds it is enabled.
 */
public interface RainFyApi {

    /** @param name used in rain files, case ignored. A built-in name cannot be replaced. */
    void registerAction(Plugin owner, String name, ActionKind kind, RainAction action);

    void registerCondition(Plugin owner, String name, RainCondition condition);

    void registerEffect(Plugin owner, String name, RainEffect effect);

    /** Announced and running rains. */
    Collection<? extends RunningRain> active();

    /** The rain that works for the player right now, or null. */
    RunningRain rainOf(Player player);

    /** Ids of all loaded rains. */
    Collection<String> rains();

    /**
     * Start a rain. Any thread.
     *
     * @param zone            global, world:x, region:x, an id from zones.yml, or null for the default of the rain
     * @param durationSeconds 0 for the default of the rain
     * @param countdown       false to start without the announcement
     */
    CompletableFuture<StartResult> start(String rain, String zone, int durationSeconds, boolean countdown);

    /** Any thread. */
    void stop(RunningRain rain);
}
