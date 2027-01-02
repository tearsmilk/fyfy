package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.EndReason;
import me.tearsmilk.rainfy.api.RainAction;
import me.tearsmilk.rainfy.api.RainCondition;
import me.tearsmilk.rainfy.api.RainEffect;
import me.tearsmilk.rainfy.api.RainFyApi;
import me.tearsmilk.rainfy.api.RunningRain;
import me.tearsmilk.rainfy.api.StartResult;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The public API on top of the services. */
public final class Api implements RainFyApi, Listener {

    private final RainFyPlugin plugin;

    public Api(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void registerAction(Plugin owner, String name, ActionKind kind, RainAction action) {
        plugin.registry().addAction(owner, name, kind, action);
    }

    @Override
    public void registerCondition(Plugin owner, String name, RainCondition condition) {
        plugin.registry().addCondition(owner, name, condition);
    }

    @Override
    public void registerEffect(Plugin owner, String name, RainEffect effect) {
        plugin.registry().addEffect(owner, name, effect);
    }

    @Override
    public Collection<? extends RunningRain> active() {
        return new ArrayList<>(plugin.service().active());
    }

    @Override
    public RunningRain rainOf(Player player) {
        return plugin.tracker().rainOf(player);
    }

    @Override
    public Collection<String> rains() {
        List<String> out = new ArrayList<>();
        for (Rain r : plugin.rains().all()) {
            out.add(r.id);
        }
        return out;
    }

    @Override
    public CompletableFuture<StartResult> start(String rain, String zone, int durationSeconds, boolean countdown) {
        CompletableFuture<StartResult> result = new CompletableFuture<>();
        plugin.sched().runGlobal(() -> result.complete(
                plugin.service().start(plugin.rains().get(rain), zone, durationSeconds * 20, countdown, null, "API")));
        return result;
    }

    @Override
    public void stop(RunningRain rain) {
        plugin.sched().runGlobal(() -> plugin.service().stop((ActiveRain) rain, EndReason.STOPPED));
    }

    @EventHandler
    public void onDisable(PluginDisableEvent e) {
        plugin.registry().removeAll(e.getPlugin());
    }
}
