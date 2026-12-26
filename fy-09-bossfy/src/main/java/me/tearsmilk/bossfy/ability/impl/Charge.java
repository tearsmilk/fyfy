package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** charge: a lane on the floor, then the boss runs along it. Against a wall it stuns itself and is open for hits. */
public final class Charge implements Ability {

    private final double length;
    private final double width;
    private final double speed;
    private final int warn;
    private final int times;
    private final int stun;
    private final double exposed;
    private final Blow blow;
    private final String sound;

    public Charge(Params p) {
        length = p.number("length", 14, 3, 60);
        width = p.number("width", 2.5, 1, 10);
        speed = p.number("speed", 0.9, 0.2, 2.5);
        warn = Math.max(10, p.ticks("warn", 1, 30));
        times = p.integer("times", 1, 1, 10);
        stun = p.ticks("stun", 0, 30);
        exposed = p.number("exposed", 1.5, 1, 10);
        blow = new Blow(p, 12, 1.2);
        sound = p.string("sound", "entity.ravager.roar");
    }

    @Override
    public void cast(AbilityContext ctx) {
        rush(ctx, 1);
    }

    private void rush(AbilityContext ctx, int n) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        Location from = Kit.ground(ctx, ctx.bossAt());
        Vector way = Kit.flat(from, target.getLocation());
        double wide = Math.max(width, ctx.boss().halfWidth() * 2 + 0.8);
        Area lane = Area.line(from, way, length, wide);
        int run = (int) Math.ceil(length / speed);
        ctx.busy(warn + run);
        ctx.hold(warn);
        ctx.boss().face(target.getLocation());
        ctx.sound(from, sound, 1.5f, 1);
        ctx.warn(lane, warn, () -> {
            ctx.boss().push(way.clone().multiply(speed), run);
            Set<UUID> touched = new HashSet<>();
            Location[] last = {ctx.bossAt()};
            boolean[] done = {false};
            ctx.repeat(1, run, i -> {
                if (done[0]) {
                    return;
                }
                Location at = ctx.bossAt();
                ctx.particle("poof", at, 2, 0.3, 0.02);
                for (Player p : ctx.inside(lane)) {
                    if (Kit.near(p, at, ctx.boss().halfWidth() + 1) && touched.add(p.getUniqueId())) {
                        blow.hit(ctx, p, at);
                    }
                }
                boolean crashed = i > 2 && (!ctx.boss().pushed() || Kit.distance(at, last[0]) < speed * 0.2);
                last[0] = at;
                if (crashed || i == run - 1) {
                    done[0] = true;
                    ctx.boss().stopPush();
                    if (crashed && stun > 0) {
                        ctx.sound(at, "entity.zombie.attack_wooden_door", 1.5f, 0.6f);
                        Kit.expose(ctx, stun, exposed);
                    } else if (n < times) {
                        ctx.later(4, () -> rush(ctx, n + 1));
                    }
                }
            });
        });
    }
}
