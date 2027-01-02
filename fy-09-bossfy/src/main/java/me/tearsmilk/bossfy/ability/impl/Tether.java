package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * tether: a chain on one player. mode leash: do not go farther from the place where it hangs than its length.
 * mode drain: it drinks health for the boss until he runs farther than its length.
 */
public final class Tether implements Ability {

    private final boolean drain;
    private final int warn;
    private final int time;
    private final double length;
    private final double heal;
    private final Blow blow;

    public Tether(Params p) {
        drain = p.choice("mode", "leash", "leash", "drain").equals("drain");
        warn = Math.max(10, p.ticks("warn", 1, 30));
        time = Math.max(20, p.ticks("time", 7, 120));
        length = p.number("length", drain ? 12 : 6, 2, 60);
        heal = p.number("heal", 100, 0, 1000) / 100;
        blow = new Blow(p, drain ? 4 : 7, 0);
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player p = ctx.target();
        if (p == null) {
            return;
        }
        ctx.busy(warn);
        Location hook = Kit.ground(ctx, p.getLocation());
        ctx.sound(ctx.bossAt(), "block.chain.place", 2, 0.6f);
        ctx.repeat(4, warn / 4, i -> ctx.beam(ctx.boss().middle(), p.getLocation().add(0, 1, 0), new int[] {255, 255, 255}, 1.2));
        boolean[] over = {false};
        ctx.later(warn, () -> ctx.repeat(2, time / 2, i -> {
            if (over[0] || !ctx.fight().canTarget(p)) {
                return;
            }
            Location from = drain ? ctx.bossAt() : hook;
            double d = Kit.distance(p.getLocation(), from);
            if (i % 2 == 0) {
                ctx.beam(drain ? ctx.boss().middle() : hook.clone().add(0, 0.3, 0), p.getLocation().add(0, 1, 0), d > length * 0.8 != drain ? Kit.DANGER : ctx.color(), 0.6);
                if (!drain && i % 10 == 0) {
                    Area.circle(hook.clone().add(0, 0.15, 0), length).outline(1).forEach(l -> ctx.dust(l, ctx.color(), 1));
                }
            }
            if (d > length) {
                if (drain) {
                    over[0] = true;
                    ctx.sound(p.getLocation(), "block.chain.break", 2, 1);
                } else if (i % 5 == 0) {
                    ctx.sound(p.getLocation(), "block.chain.hit", 2, 0.7f);
                    blow.hit(ctx, p, null);
                    Vector back = Kit.flat(p.getLocation(), hook).multiply(Math.min(1.4, 0.4 + (d - length) * 0.25)).setY(0.25);
                    ctx.push(p, back);
                }
            } else if (drain && i % 10 == 9) {
                double was = p.getHealth();
                blow.hit(ctx, p, null);
                ctx.heal(Math.max(0, was - p.getHealth()) * heal * 5); // the boss has far more health than a player
            }
        }));
    }
}
