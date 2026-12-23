package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.RainCondition;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.PlayerTracker;
import me.tearsmilk.rainfy.util.Ranges;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/** Runs action lists: picks the players, moves to the right thread, checks the modifiers. */
public final class Actions {

    private final RainFyPlugin plugin;
    private final ActionRegistry registry;

    public Actions(RainFyPlugin plugin, ActionRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
    }

    public void run(List<Step> steps, RainContext ctx) {
        for (Step s : steps) {
            if (s.delay <= 0) {
                spread(s, ctx);
                continue;
            }
            Runnable later = () -> {
                boolean after = ctx.trigger() == Trigger.ON_END || ctx.trigger() == Trigger.ON_TOP_PLAYER || ctx.trigger() == Trigger.ON_ANNOUNCE;
                if (after || !ctx.rain().ended()) {
                    spread(s, ctx);
                }
            };
            if (ctx.player() != null) {
                plugin.sched().entityLater(ctx.player(), later, s.delay);
            } else if (ctx.placed()) {
                plugin.sched().regionLater(ctx.location(), later, s.delay);
            } else {
                plugin.sched().globalLater(later, s.delay);
            }
        }
    }

    /** Decide who the step is for. */
    private void spread(Step s, RainContext ctx) {
        ActionRegistry.ActionSpec spec = s.name == null ? null : registry.action(s.name);
        if (s.name != null && spec == null) {
            return; // reported while loading; the plugin that adds it may be missing now
        }
        if (s.to != null && !s.to.equals("player")) {
            Location from = s.to.equals("nearby") ? ctx.location() : null;
            for (Player p : crowd(ctx)) {
                PlayerTracker.State state = plugin.tracker().state(p);
                if (s.to.equals("wet") && (state == null || state.cover() != PlayerTracker.Cover.NONE)
                        || s.to.equals("sheltered") && (state == null || state.cover() == PlayerTracker.Cover.NONE)) {
                    continue;
                }
                RainContext copy = ctx.copyFor(p);
                plugin.sched().run(p, () -> {
                    Location now = p.getLocation();
                    if (from == null || from.getWorld() == now.getWorld() && from.distanceSquared(now) <= s.radius * s.radius) {
                        execute(s, copy);
                    }
                });
            }
            return;
        }
        if (ctx.player() != null) {
            plugin.sched().run(ctx.player(), () -> execute(s, ctx));
        } else if (spec == null || spec.kind == ActionKind.SERVER) {
            execute(s, ctx);
        } else if (spec.kind == ActionKind.PLACE && ctx.placed()) {
            plugin.sched().run(ctx.location(), () -> execute(s, ctx));
        } else {
            for (Player p : crowd(ctx)) {
                RainContext copy = ctx.copyFor(p);
                plugin.sched().run(p, () -> execute(s, copy));
            }
        }
    }

    private Collection<Player> crowd(RainContext ctx) {
        if (ctx.trigger() != Trigger.ON_ANNOUNCE) {
            return ctx.rain() instanceof ActiveRain ? ((ActiveRain) ctx.rain()).crowd() : ctx.rain().players();
        }
        // Nobody has entered yet: everybody the tracker saw in the zone during the countdown.
        List<Player> out = new ArrayList<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (plugin.sched().isFolia() || ctx.rain().contains(p.getLocation())) {
                out.add(p);
            }
        }
        return out;
    }

    private void execute(Step s, RainContext ctx) {
        try {
            if (ctx.trigger() == Trigger.ON_ANNOUNCE && ctx.player() != null && !ctx.rain().contains(ctx.player().getLocation())) {
                return;
            }
            if (!passes(s, ctx)) {
                if (s.otherwise != null) {
                    run(s.otherwise, ctx);
                }
                return;
            }
            if (s.children == null) {
                registry.action(s.name).action.run(ctx, s.args);
            } else if (s.pick <= 0 || s.pick >= s.children.size()) {
                run(s.children, ctx);
            } else {
                run(pick(s.children, s.pick), ctx);
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, s.where + ": action '" + (s.name == null ? "group" : s.name) + "' failed", e);
        }
    }

    /** Random different steps, each by its weight; those with weight 0 never come. */
    static List<Step> pick(List<Step> from, int count) {
        List<Step> left = new ArrayList<>(from);
        left.removeIf(s -> s.weight <= 0);
        List<Step> out = new ArrayList<>();
        while (out.size() < count && !left.isEmpty()) {
            double total = 0;
            for (Step s : left) {
                total += s.weight;
            }
            double at = ThreadLocalRandom.current().nextDouble() * total;
            int i = 0;
            while (i < left.size() - 1 && (at -= left.get(i).weight) >= 0) {
                i++;
            }
            out.add(left.remove(i));
        }
        return out;
    }

    private boolean passes(Step s, RainContext ctx) {
        if (s.chance != null && ThreadLocalRandom.current().nextDouble() * 100D >= Ranges.roll(ctx.fill(s.chance), 0)) {
            return false;
        }
        for (Step.Check c : s.checks) {
            RainCondition condition = registry.condition(c.name);
            if (condition == null || condition.test(ctx, c.args) == c.not) {
                return false;
            }
        }
        // Last, so that a failed chance or condition does not use up the limit.
        return s.cooldown <= 0 && s.limit <= 0 || !(ctx.rain() instanceof ActiveRain)
                || ((ActiveRain) ctx.rain()).permit(s.number + ":" + (ctx.player() == null ? "" : ctx.player().getUniqueId()),
                s.cooldown, s.limit);
    }
}
