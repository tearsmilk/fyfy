package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** safe: the whole arena burns except a few green circles. Reach one in time. */
public final class Safe implements Ability {

    private final int count;
    private final double radius;
    private final int warn;
    private final double spread;
    private final Blow blow;
    private final String sound;
    private final String particle;

    public Safe(Params p) {
        count = p.integer("count", 2, 1, 12);
        radius = p.number("radius", 3, 1, 20);
        warn = Math.max(30, p.ticks("warn", 3.5, 60));
        spread = p.number("spread", 14, 2, 60);
        blow = new Blow(p, 18, 0);
        sound = p.string("sound", "entity.generic.explode");
        particle = p.string("particle", "explosion");
    }

    @Override
    public void cast(AbilityContext ctx) {
        Location middle = Kit.middle(ctx);
        List<Area> safe = new ArrayList<>();
        for (int i = 0; i < count * 6 && safe.size() < count; i++) {
            Location at = ctx.place(middle, 0, spread);
            if (at != null && safe.stream().noneMatch(a -> Kit.distance(a.center, at) < radius * 2)) {
                safe.add(Area.circle(at, radius));
            }
        }
        if (safe.isEmpty()) {
            return;
        }
        ctx.busy(warn);
        ctx.hold(warn);
        ctx.sound(middle, "block.beacon.power_select", 2, 0.6f);
        List<Location> floor = new ArrayList<>();
        for (Location l : Area.circle(middle, Kit.reach(ctx)).fill(2)) {
            if (ctx.arena().contains(l) && safe.stream().noneMatch(a -> a.contains(l))) {
                floor.add(l.add(0, 0.15, 0));
            }
        }
        ctx.repeat(5, warn / 5, i -> {
            for (Area a : safe) {
                a.outline(0.7).forEach(l -> ctx.dust(l.add(0, 0.2, 0), Kit.SAFE, 1));
                ctx.dust(a.center.clone().add(0, 1 + i % 4 * 0.5, 0), Kit.SAFE, 3);
            }
            double progress = i * 5D / warn;
            for (Location l : floor) {
                if (ctx.random().nextDouble() < 0.15 + progress * 0.5) {
                    ctx.dust(l, Kit.DANGER, 1);
                }
            }
            if (i % 2 == 0) {
                ctx.sound(middle, "block.note_block.bell", 2, (float) (0.6 + progress));
            }
        });
        ctx.later(warn, () -> {
            ctx.sound(middle, sound, 2, 0.7f);
            floor.forEach(l -> {
                if (ctx.random().nextInt(4) == 0) {
                    ctx.particle(particle, l, 1, 0.3, 0);
                }
            });
            for (Player p : ctx.targets()) {
                if (Kit.reached(ctx, middle, p.getLocation()) && safe.stream().noneMatch(a -> a.contains(p.getLocation()))) {
                    blow.hit(ctx, p, null);
                }
            }
        });
    }
}
