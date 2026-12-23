package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** pull: for a time everybody is drawn to the boss, pushed away or carried aside. A blast around the boss may end it. */
public final class Pull implements Ability {

    private final String mode;
    private final int time;
    private final double radius;
    private final double strength;
    private final double blast;
    private final Blow blow;
    private final String sound;

    public Pull(Params p) {
        mode = p.choice("mode", "in", "in", "out", "aside");
        time = Math.max(10, p.ticks("time", 3, 60));
        radius = p.number("radius", 20, 2, 60);
        strength = p.number("strength", 0.35, 0.05, 2);
        blast = p.number("blast-radius", mode.equals("in") ? 5 : 0, 0, 30);
        blow = new Blow(p, 13, 1);
        sound = p.string("sound", "entity.phantom.flap");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(time);
        ctx.hold(time);
        Vector aside = Kit.turned(new Vector(1, 0, 0), ctx.random().nextInt(8) * 45);
        ctx.repeat(5, time / 5, i -> {
            Location at = ctx.bossAt();
            ctx.sound(at, sound, 1.2f, 0.6f + i * 0.04f);
            for (Player p : ctx.targets()) {
                double d = Kit.distance(p.getLocation(), at);
                if (d > radius || mode.equals("in") && d < ctx.boss().halfWidth() + 1) {
                    continue;
                }
                Vector v = mode.equals("aside") ? aside.clone() : Kit.flat(p.getLocation(), at).multiply(mode.equals("in") ? 1 : -1);
                ctx.push(p, v.multiply(strength).setY(p.getVelocity().getY()));
                Location trace = p.getLocation().add(0, 0.8, 0);
                ctx.beam(trace, trace.clone().add(v.clone().setY(0).normalize().multiply(1.6)), ctx.color(), 0.4);
            }
        });
        if (blast > 0) {
            Area area = Area.circle(Kit.ground(ctx, ctx.bossAt()), blast);
            ctx.warn(area, time, () -> {
                Kit.burst(ctx, area, "explosion", "entity.generic.explode");
                blow.hit(ctx, area);
            });
        }
    }
}
