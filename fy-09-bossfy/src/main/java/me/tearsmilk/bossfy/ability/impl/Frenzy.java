package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** frenzy: faster, with quick blows before itself, but it takes more damage. Run round it or use the moment. */
public final class Frenzy implements Ability {

    private final int time;
    private final int every;
    private final int warn;
    private final double speed;
    private final double taken;
    private final Mark mark;
    private final Blow blow;
    private final String sound;

    public Frenzy(Params p) {
        time = Math.max(20, p.ticks("time", 6, 120));
        every = Math.max(10, p.ticks("every", 1.3, 20));
        warn = Math.max(8, p.ticks("warn", 0.5, 10));
        speed = p.number("speed", 1.5, 0.1, 5);
        taken = p.number("taken", 130, 0, 1000) / 100;
        mark = new Mark(p, "cone", 4, 100);
        blow = new Blow(p, 8, 0.5);
        sound = p.string("sound", "entity.player.attack.strong");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(time);
        ctx.sound(ctx.bossAt(), "entity.ravager.roar", 2, 1.3f);
        ctx.boss().speed(ctx.fight().phase().speed * speed);
        ctx.onClose(() -> ctx.boss().speed(ctx.fight().phase().speed));
        ctx.filter(hit -> hit.damage *= taken);
        ctx.repeat(4, time / 4, i -> {
            ctx.particle("angry_villager", ctx.boss().middle().add(0, 0.8, 0), 1, 0.5, 0);
            ctx.dust(ctx.boss().middle(), Kit.DANGER, 3);
        });
        ctx.repeat(every, time / every, i -> {
            Player p = ctx.nearest(ctx.bossAt());
            if (p == null || Kit.distance(p.getLocation(), ctx.bossAt()) > mark.radius + 1) {
                return;
            }
            Location at = Kit.ground(ctx, ctx.bossAt());
            ctx.hold(warn);
            ctx.boss().face(p.getLocation());
            Area area = mark.at(at, Kit.flat(at, p.getLocation()));
            ctx.warn(area, warn, () -> {
                Kit.burst(ctx, area, "sweep_attack", sound);
                blow.hit(ctx, area);
            });
        });
    }
}
