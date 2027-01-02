package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** combo: a learned row of blows, each with its own shape, side and time. Remember the order. */
public final class Combo implements Ability {

    private static final class Step {
        final Mark mark;
        final double turn;
        final int warn;
        final double dash;
        final boolean aim;
        final Blow blow;
        final String sound;

        Step(Params p) {
            mark = new Mark(p, "cone", 5, 120);
            turn = p.number("turn", 0, -180, 180);
            warn = Math.max(6, p.ticks("warn", 0.7, 30));
            dash = p.number("dash", 0, 0, 12);
            aim = p.flag("aim", true);
            blow = new Blow(p, 9, 0.4);
            sound = p.string("sound", "entity.player.attack.sweep");
            p.finish();
        }
    }

    private final List<Step> steps = new ArrayList<>();
    private int total;

    public Combo(Params p) {
        for (Params s : p.children("steps", "step")) {
            Step step = new Step(s);
            steps.add(step);
            total += step.warn + 4;
        }
        if (steps.isEmpty()) {
            p.problem("needs 'steps', a list of blows");
        }
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(total);
        ctx.hold(total);
        step(ctx, 0, null);
    }

    private void step(AbilityContext ctx, int n, Vector before) {
        Player target = n < steps.size() ? ctx.target() : null;
        if (target == null) {
            return;
        }
        Step s = steps.get(n);
        Location at = Kit.ground(ctx, ctx.bossAt());
        Vector way = s.aim || before == null ? Kit.flat(at, target.getLocation()) : before;
        if (s.dash > 0) {
            double free = Math.max(0, Math.min(s.dash, Kit.sight(at.clone().add(0, 1, 0), way, s.dash + 1) - 1));
            free = Math.min(free, Math.max(0, Kit.distance(at, target.getLocation()) - 1.5));
            at = Kit.ground(ctx, ctx.clamp(at.clone().add(way.clone().multiply(free)).add(0, 0.5, 0), 1));
            ctx.particle("cloud", ctx.bossAt().add(0, 0.5, 0), 8, 0.3, 0.05);
            ctx.boss().teleport(at);
        }
        ctx.boss().face(at.clone().add(way));
        Area area = s.mark.at(at, Kit.turned(way, s.turn));
        ctx.warn(area, s.warn, () -> {
            Kit.burst(ctx, area, "sweep_attack", s.sound);
            s.blow.hit(ctx, area);
            ctx.later(4, () -> step(ctx, n + 1, way));
        });
    }
}
