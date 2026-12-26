package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** bulwark: a shield in front that turns slowly after the target. Hits from the front do nothing, go round it. */
public final class Bulwark implements Ability {

    private final int warn;
    private final int time;
    private final double half;
    private final double turn;
    private final double factor;
    private final double push;

    public Bulwark(Params p) {
        warn = Math.max(5, p.ticks("warn", 0.8, 30));
        time = Math.max(20, p.ticks("time", 7, 120));
        half = Math.toRadians(p.number("angle", 170, 20, 340) / 2);
        turn = p.number("turn", 45, 0, 360);
        factor = p.number("back-damage", 1.3, 0, 10);
        push = p.number("push", 0.6, 0, 3);
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player first = ctx.target();
        if (first == null) {
            return;
        }
        Vector[] look = {Kit.flat(ctx.bossAt(), first.getLocation())};
        ctx.busy(warn);
        ctx.hold(warn + time);
        ctx.sound(ctx.bossAt(), "item.armor.equip_netherite", 2, 0.7f);
        ctx.repeat(2, (warn + time) / 2, i -> {
            Player p = ctx.target();
            if (p != null) {
                Vector to = Kit.flat(ctx.bossAt(), p.getLocation());
                double off = Math.toDegrees(Math.atan2(look[0].getZ() * to.getX() - look[0].getX() * to.getZ(), look[0].dot(to)));
                look[0] = Kit.turned(look[0], Math.max(-turn / 10, Math.min(turn / 10, off)));
            }
            ctx.boss().face(ctx.bossAt().add(look[0]));
            if (i % 2 == 0) {
                double r = ctx.boss().halfWidth() + 1;
                for (double a = -half; a <= half; a += 0.3) {
                    Vector v = Kit.turned(look[0], Math.toDegrees(a)).multiply(r);
                    for (double y = 0.3; y < 2.4; y += 0.7) {
                        ctx.dust(ctx.bossAt().add(v.getX(), y, v.getZ()), ctx.color(), 1);
                    }
                }
            }
        });
        ctx.later(warn, () -> ctx.filter(hit -> {
            Location from = hit.source.getLocation();
            if (look[0].dot(Kit.flat(ctx.bossAt(), hit.melee ? from : hit.player.getLocation())) >= Math.cos(half)) {
                hit.damage = 0;
                ctx.sound(ctx.bossAt(), "item.shield.block", 1.2f, 0.9f);
                if (hit.melee && push > 0) {
                    ctx.push(hit.player, Kit.flat(ctx.bossAt(), from).multiply(push).setY(0.25));
                }
            } else {
                hit.damage *= factor;
                ctx.particle("crit", ctx.boss().middle(), 6, 0.3, 0.2);
            }
        }));
        ctx.later(warn + time, () -> {});
    }
}
