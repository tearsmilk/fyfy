package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** slam: a mark on the floor, then a blow. Leave the mark in time and nothing happens. */
public final class Slam implements Ability {

    private final String shape;
    private final boolean onTarget;
    private final double radius;
    private final double inner;
    private final double width;
    private final double angle;
    private final int warn;
    private final Blow blow;
    private final String sound;
    private final String particle;

    public Slam(Params p) {
        shape = p.choice("shape", "circle", "circle", "ring", "cone", "line");
        onTarget = p.choice("at", "boss", "boss", "target").equals("target");
        radius = p.number("radius", 5, 1, 40);
        inner = p.number("inner", 0, 0, 39);
        width = p.number("width", 3, 0.5, 20);
        angle = p.number("angle", 90, 10, 360);
        warn = Math.max(10, p.ticks("warn", 1.5, 30));
        blow = new Blow(p, 10, 0.8);
        sound = p.string("sound", "entity.generic.explode");
        particle = p.string("particle", "explosion");
        if (inner >= radius) {
            p.problem("'inner' must be lower than 'radius', nobody could be hit");
        }
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        Location boss = ctx.bossAt();
        Location under = ctx.floor(onTarget ? target.getLocation() : boss);
        Location center = under == null ? boss : under;
        Vector way = target.getLocation().toVector().subtract(boss.toVector());
        Area area;
        switch (shape) {
            case "ring": area = Area.ring(center, inner, radius); break;
            case "cone": area = Area.cone(center, way, radius, angle); break;
            case "line": area = Area.line(center, way, radius, width); break;
            default: area = Area.circle(center, radius);
        }
        ctx.busy(warn);
        ctx.hold(warn + 5);
        ctx.boss().face(target.getLocation());
        ctx.warn(area, warn, () -> {
            ctx.sound(center, sound, 1.5f, 0.8f);
            area.fill(2.5).forEach(l -> ctx.particle(particle, l.add(0, 0.3, 0), 1, 0.2, 0));
            blow.hit(ctx, area);
        });
    }
}
