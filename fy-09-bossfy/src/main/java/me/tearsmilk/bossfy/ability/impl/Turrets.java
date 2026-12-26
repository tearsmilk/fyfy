package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** turrets: things that shoot at the nearest player until they are broken. */
public final class Turrets implements Ability {

    private final EntityType entity;
    private final String name;
    private final int count;
    private final double health;
    private final int time;
    private final int every;
    private final double speed;
    private final double range;
    private final Blow blow;
    private final String sound;

    public Turrets(Params p) {
        entity = p.entity("entity", "END_CRYSTAL");
        name = p.text("name", "");
        count = p.integer("count", 2, 1, 10);
        health = p.number("health", 20, 1, 1e6);
        time = Math.max(20, p.ticks("time", 14, 300));
        every = Math.max(10, p.ticks("every", 1.8, 30));
        speed = p.number("speed", 0.6, 0.1, 3);
        range = p.number("range", 20, 3, 80);
        blow = new Blow(p, 5, 0.2);
        sound = p.string("sound", "entity.arrow.shoot");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(15);
        List<Breakable> all = new ArrayList<>();
        for (int i = 0; entity != null && i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), 4, 14);
            Breakable b = at == null ? null : ctx.breakable(at, entity, name, Kit.tough(ctx, health), by -> ctx.sound(at, "entity.item.break", 2, 0.7f));
            if (b != null) {
                Cage.crystal(b);
                all.add(b);
                ctx.sound(at, "block.piston.extend", 1.5f, 1.2f);
            }
        }
        for (int i = 0; i < all.size(); i++) {
            Breakable b = all.get(i);
            ctx.later(1 + i * 7, () -> ctx.repeat(every, time / every, n -> shoot(ctx, b)));
        }
        ctx.later(time + every, () -> all.forEach(Breakable::remove));
    }

    private void shoot(AbilityContext ctx, Breakable b) {
        Player p = b.alive() ? ctx.nearest(b.entity.getLocation()) : null;
        if (p == null || p.getLocation().distance(b.entity.getLocation()) > range) {
            return;
        }
        Location from = b.entity.getLocation().add(0, 1, 0);
        Location to = p.getLocation().add(0, 1, 0);
        ctx.beam(from, to, ctx.color(), 1);
        ctx.later(8, () -> { // it shoots where the line was
            if (b.alive()) {
                Vector v = to.toVector().subtract(from.toVector());
                ctx.sound(from, sound, 1.2f, 1.3f);
                ctx.bolt(from, v, speed, 0, 0.3, 0, 80, ctx.color(), hit -> blow.hit(ctx, hit, from), null);
            }
        });
    }
}
