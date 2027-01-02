package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.RainEffect;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.api.event.*;
import org.bukkit.event.Cancellable;

import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

/** The single way every moment of a rain goes: Bukkit event, then registered effects, then the actions of the config. */
public final class Dispatcher {

    private final RainFyPlugin plugin;

    public Dispatcher(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Event, effects and all blocks of the trigger. @return false when the event was cancelled */
    public boolean fire(ActiveRain rain, RainContext ctx) {
        return fire(rain, ctx, rain.rain.blocks(ctx.trigger()));
    }

    /** The same for the blocks that are due. */
    boolean fire(ActiveRain rain, RainContext ctx, List<Block> blocks) {
        if (!event(ctx)) {
            return false;
        }
        actions(rain, ctx, blocks);
        return true;
    }

    void actions(ActiveRain rain, RainContext ctx, List<Block> blocks) {
        for (String name : rain.rain.effects) {
            RainEffect effect = plugin.registry().effect(name);
            if (effect != null) {
                try {
                    effect.on(ctx.trigger(), ctx);
                } catch (RuntimeException | LinkageError e) {
                    plugin.getLogger().log(Level.WARNING, "Effect '" + name + "' failed at " + ctx.trigger().key(), e);
                }
            }
        }
        for (Block b : blocks) {
            plugin.actions().run(b.steps, ctx);
        }
    }

    /** @return false when cancelled */
    boolean event(RainContext ctx) {
        RainEvent event = create(ctx);
        plugin.getServer().getPluginManager().callEvent(event);
        return !(event instanceof Cancellable) || !((Cancellable) event).isCancelled();
    }

    private static RainEvent create(RainContext ctx) {
        switch (ctx.trigger()) {
            case ON_ANNOUNCE: return new RainAnnounceEvent(ctx);
            case ON_START: return new RainStartEvent(ctx);
            case ON_SECOND: return new RainSecondEvent(ctx);
            case ON_INTERVAL: return new RainIntervalEvent(ctx);
            case ON_PLAYER_ENTER: return new RainPlayerEnterEvent(ctx);
            case ON_PLAYER_LEAVE: return new RainPlayerLeaveEvent(ctx);
            case ON_PLAYER_WET: return new RainPlayerWetEvent(ctx);
            case ON_PLAYER_SHELTERED: return new RainPlayerShelteredEvent(ctx);
            case ON_DROP_SPAWN: return new RainDropSpawnEvent(ctx);
            case ON_DROP_LAND: return new RainDropLandEvent(ctx);
            case ON_DROP_PICKUP: return new RainDropPickupEvent(ctx);
            case ON_DROP_HIT_PLAYER: return new RainDropHitPlayerEvent(ctx);
            case ON_PLAYER_KILL: return new RainPlayerKillEvent(ctx);
            case ON_PLAYER_DEATH: return new RainPlayerDeathEvent(ctx);
            case ON_MOB_KILL: return new RainMobKillEvent(ctx);
            case ON_PHASE: return new RainPhaseEvent(ctx);
            case ON_END: return new RainEndEvent(ctx);
            default: return new RainTopPlayerEvent(ctx);
        }
    }

    static List<Block> only(Block block) {
        return Collections.singletonList(block);
    }
}
