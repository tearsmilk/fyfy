package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** blink: the boss vanishes, stands behind the target and strikes before him. Turn round and step aside. */
public final class Blink implements Ability {

    private final int times;
    private final int warn;
    private final double behind;
    private final Mark mark;
    private final Blow blow;
    private final String sound;

    public Blink(Params p) {
        times = p.integer("times", 1, 1, 12);
        warn = Math.max(8, p.ticks("warn", 0.8, 30));
        behind = p.number("behind", 2.5, 1, 12);
        mark = new Mark(p, "cone", 4.5, 110);
        blow = new Blow(p, 11, 0.6);
        sound = p.string("sound", "entity.player.attack.sweep");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(times * (warn + 8));
        jump(ctx, 1);
    }

    private void jump(AbilityContext ctx, int n) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        Location to = spot(ctx, target, behind);
        smoke(ctx, ctx.bossAt());
        ctx.boss().teleport(to);
        smoke(ctx, to);
        ctx.hold(warn + 5);
        ctx.boss().face(target.getLocation());
        Area area = mark.at(to, Kit.flat(to, target.getLocation()));
        ctx.warn(area, warn, () -> {
            Kit.burst(ctx, area, "sweep_attack", sound);
            blow.hit(ctx, area);
            if (n < times) {
                ctx.later(6, () -> jump(ctx, n + 1));
            }
        });
    }

    /** A free place behind somebody, on the floor and in the arena. */
    static Location spot(AbilityContext ctx, Player target, double behind) {
        Location at = target.getLocation();
        Location to = ctx.floor(ctx.clamp(at.clone().subtract(Kit.flat(at.getDirection()).multiply(behind)), 1));
        if (to == null || Math.abs(to.getY() - at.getY()) > 2.5 || !to.clone().add(0, 0.1, 0).getBlock().isPassable()
                || !to.clone().add(0, 1.1, 0).getBlock().isPassable()) {
            to = ctx.place(at, 1.5, 4);
        }
        return to == null ? ctx.bossAt() : to;
    }

    static void smoke(AbilityContext ctx, Location at) {
        ctx.particle("large_smoke", at.clone().add(0, 1, 0), 20, 0.4, 0.03);
        ctx.sound(at, "entity.enderman.teleport", 1, 1);
    }
}
