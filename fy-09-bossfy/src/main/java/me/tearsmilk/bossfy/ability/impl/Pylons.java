package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** pylons: while they stand the boss cannot be hurt. All broken: it is dazed. Too slow: everybody is hit. */
public final class Pylons implements Ability {

    private final EntityType entity;
    private final String name;
    private final int count;
    private final double health;
    private final int time;
    private final double heal;
    private final int stun;
    private final double exposed;
    private final double min;
    private final double max;
    private final Blow blow;

    public Pylons(Params p) {
        entity = p.entity("entity", "END_CRYSTAL");
        name = p.text("name", "");
        count = p.integer("count", 3, 1, 12);
        health = p.number("health", 25, 1, 1e6);
        time = Math.max(40, p.ticks("time", 20, 300));
        heal = p.number("heal", 0, 0, 100) / 100;
        stun = p.ticks("stun", 4, 60);
        exposed = p.number("exposed", 1.5, 1, 10);
        min = p.number("min-distance", 5, 0, 60);
        max = p.number("max-distance", 12, 1, 80);
        blow = new Blow(p, 15, 0.5);
    }

    @Override
    public void cast(AbilityContext ctx) {
        if (entity == null) {
            return;
        }
        List<Breakable> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), min, Math.max(min, max));
            Breakable b = at == null ? null : ctx.breakable(at, entity, name, Kit.tough(ctx, health), by ->
                    ctx.sound(ctx.bossAt(), "block.glass.break", 2, 0.8f));
            if (b != null) {
                Cage.crystal(b);
                all.add(b);
            }
        }
        if (all.isEmpty()) {
            return; // nothing to break: never a boss that cannot be hurt
        }
        ctx.busy(20);
        ctx.sound(ctx.bossAt(), "block.end_portal_frame.fill", 2, 0.6f);
        ctx.filter(hit -> {
            if (alive(all) > 0) {
                hit.damage = 0;
                ctx.sound(ctx.bossAt(), "item.shield.block", 1, 1.2f);
            }
        });
        boolean[] done = {false};
        ctx.repeat(10, time / 10, i -> {
            if (done[0]) {
                return;
            }
            if (alive(all) == 0) {
                done[0] = true;
                if (stun > 0) {
                    Kit.expose(ctx, stun, exposed);
                }
                return;
            }
            for (Breakable b : all) {
                if (b.alive()) {
                    ctx.beam(b.entity.getLocation().add(0, 1, 0), ctx.boss().middle(), ctx.color(), 1.1);
                }
            }
            if (heal > 0 && i % 2 == 1) {
                ctx.heal(ctx.fight().ledger.max() * heal * alive(all) / count);
            }
        });
        ctx.later(time + 1, () -> {
            if (!done[0]) {
                done[0] = true;
                all.forEach(Breakable::remove);
                if (blow.damage > 0) {
                    ctx.particle("explosion_emitter", ctx.boss().middle(), 1, 0, 0);
                    ctx.sound(ctx.bossAt(), "entity.generic.explode", 2, 0.6f);
                    for (Player p : ctx.targets()) {
                        blow.hit(ctx, p, ctx.bossAt());
                    }
                }
            }
        });
    }

    static long alive(List<Breakable> all) {
        return all.stream().filter(Breakable::alive).count();
    }
}
