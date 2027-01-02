package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** leap: up into the air and down on the mark. Several leaps follow the target one after another. */
public final class Leap implements Ability {

    private final int times;
    private final int warn;
    private final double radius;
    private final Blow blow;
    private final String sound;

    public Leap(Params p) {
        times = p.integer("times", 1, 1, 12);
        warn = Math.max(12, p.ticks("warn", 1.2, 30));
        radius = p.number("radius", 4, 1, 20);
        blow = new Blow(p, 13, 1);
        sound = p.string("sound", "entity.generic.explode");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(times * (warn + 6));
        jump(ctx, 1);
    }

    private void jump(AbilityContext ctx, int n) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        Location from = ctx.bossAt();
        Location to = Kit.ground(ctx, ctx.clamp(target.getLocation(), ctx.boss().halfWidth() + 0.5));
        ctx.hold(warn + 6);
        ctx.boss().face(to);
        ctx.sound(from, "entity.ender_dragon.flap", 2, 0.8f);
        ctx.particle("poof", from, 15, 0.5, 0.05);
        ctx.boss().push(new Vector(0, 0.55, 0), Math.min(12, warn - 2));
        Area area = Area.circle(to, radius);
        ctx.warn(area, warn, () -> {
            ctx.boss().stopPush();
            ctx.boss().teleport(to);
            Kit.burst(ctx, area, "explosion", sound);
            blow.hit(ctx, area);
            if (n < times) {
                ctx.later(6, () -> jump(ctx, n + 1));
            }
        });
    }
}
