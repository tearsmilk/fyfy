package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** wave: a ring runs from the boss along the floor. Jump over it, or stand in one of its gaps. */
public final class Wave implements Ability {

    private final double radius;
    private final double speed;
    private final double height;
    private final int count;
    private final int every;
    private final int warn;
    private final int gaps;
    private final double gap;
    private final Blow blow;
    private final String sound;

    public Wave(Params p) {
        radius = p.number("radius", 14, 3, 60);
        speed = p.number("speed", 0.5, 0.1, 2);
        height = p.number("height", 0.45, 0.1, 4);
        count = p.integer("count", 1, 1, 20);
        every = Math.max(5, p.ticks("every", 1, 30));
        warn = Math.max(10, p.ticks("warn", 1, 30));
        gaps = p.integer("gaps", 0, 0, 12);
        gap = Math.toRadians(p.number("gap-angle", 40, 5, 170));
        blow = new Blow(p, 9, 0.6);
        sound = p.string("sound", "entity.iron_golem.damage");
        if (height > 1.2 && gaps == 0) {
            p.problem("a wave higher than 1.2 cannot be jumped over, give it 'gaps'");
        }
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.hold(warn + (count - 1) * every);
        ctx.busy(warn + (count - 1) * every);
        ctx.repeat(3, warn / 3, i -> { // the ring gathers at the feet
            Location at = Kit.ground(ctx, ctx.bossAt());
            ring(ctx, at, 4 * (1 - 3D * i / warn) + ctx.boss().halfWidth(), 0, 0);
            ctx.sound(at, "block.note_block.basedrum", 1, 0.6f + i * 0.06f);
        });
        for (int n = 0; n < count; n++) {
            ctx.later(warn + n * every, () -> run(ctx));
        }
    }

    private void run(AbilityContext ctx) {
        Location center = Kit.ground(ctx, ctx.bossAt());
        double turn = ctx.random().nextDouble() * Math.PI * 2;
        Set<UUID> touched = new HashSet<>();
        ctx.sound(center, sound, 1.5f, 0.7f);
        ctx.repeat(1, (int) Math.ceil(radius / speed), i -> {
            double r = i * speed;
            if (i % 2 == 0) {
                ring(ctx, center, r + speed, gaps, turn);
            }
            for (Player p : ctx.targets()) {
                double d = Kit.distance(p.getLocation(), center);
                if (d >= r - 0.25 && d <= r + speed + 0.25 && Math.abs(p.getLocation().getY() - center.getY()) < 6
                        && !free(Math.atan2(p.getLocation().getZ() - center.getZ(), p.getLocation().getX() - center.getX()), turn)
                        && Kit.lift(ctx, p) < height && touched.add(p.getUniqueId())) {
                    blow.hit(ctx, p, center);
                }
            }
        });
    }

    private boolean free(double angle, double turn) {
        for (int g = 0; g < gaps; g++) {
            double d = angle - turn - Math.PI * 2 * g / gaps;
            if (Math.abs(Math.atan2(Math.sin(d), Math.cos(d))) < gap / 2) {
                return true;
            }
        }
        return false;
    }

    private void ring(AbilityContext ctx, Location center, double r, int holes, double turn) {
        int n = Math.max(8, Math.min(140, (int) (r * 8)));
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            if (holes == 0 || !free(a, turn)) {
                Location l = center.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r);
                if (ctx.arena().contains(l)) {
                    ctx.dust(l, ctx.color(), 1);
                    if (height > 1) {
                        ctx.dust(l.add(0, 1, 0), ctx.color(), 1);
                    }
                }
            }
        }
    }
}
