package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** bombers: small helpers that run to players and burst beside them. Kill them on the way or lead them aside. */
public final class Bombers implements Ability {

    private final EntityType entity;
    private final String name;
    private final int count;
    private final double health;
    private final int warn;
    private final int fuse;
    private final int time;
    private final double radius;
    private final double speed;
    private final Blow blow;

    public Bombers(Params p) {
        entity = p.entity("entity", "SILVERFISH");
        name = p.text("name", "");
        count = p.integer("count", 4, 1, 20);
        health = p.number("health", 8, 1, 1024);
        warn = Math.max(5, p.ticks("warn", 0.8, 30));
        fuse = Math.max(8, p.ticks("fuse", 0.8, 10));
        time = Math.max(40, p.ticks("time", 15, 120));
        radius = p.number("radius", 3, 1, 12);
        speed = p.number("speed", 0.3, 0.05, 1);
        blow = new Blow(p, 10, 0.8);
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        ctx.sound(ctx.bossAt(), "entity.evoker.prepare_summon", 2, 1.4f);
        List<LivingEntity> all = new ArrayList<>();
        List<LivingEntity> lit = new ArrayList<>();
        for (int i = 0; entity != null && i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), 2, 9);
            if (at == null) {
                return;
            }
            ctx.repeat(4, warn / 4, n -> ctx.particle("large_smoke", at, 4, 0.2, 0.02));
            ctx.later(warn, () -> {
                LivingEntity g = ctx.guard(at, entity, name, health, 0);
                if (g != null) {
                    Compat.attribute(g, "MOVEMENT_SPEED", speed);
                    all.add(g);
                }
            });
        }
        ctx.repeat(4, (warn + time) / 4, i -> {
            for (LivingEntity g : new ArrayList<>(all)) {
                Player p = g.isValid() && !lit.contains(g) ? ctx.nearest(g.getLocation()) : null;
                if (p != null && (Kit.near(p, g.getLocation(), 2) || i == (warn + time) / 4 - 6)) {
                    lit.add(g);
                    burst(ctx, g);
                }
            }
        });
        ctx.onClose(() -> all.forEach(LivingEntity::remove));
    }

    private void burst(AbilityContext ctx, LivingEntity g) {
        Compat.attribute(g, "MOVEMENT_SPEED", 0);
        Area area = Area.circle(Kit.ground(ctx, g.getLocation()), radius);
        ctx.sound(area.center, "entity.creeper.primed", 2, 1);
        ctx.warn(area, fuse, () -> {
            if (g.isValid()) { // killed in time: nothing happens
                g.remove();
                Kit.burst(ctx, area, "explosion", "entity.generic.explode");
                blow.hit(ctx, area);
            }
        });
    }
}
