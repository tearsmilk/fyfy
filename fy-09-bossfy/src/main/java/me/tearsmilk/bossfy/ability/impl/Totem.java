package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.List;

/** totem: things that heal the boss every second until somebody breaks them. */
public final class Totem implements Ability {

    private final EntityType entity;
    private final String name;
    private final int count;
    private final double health;
    private final double heal;
    private final int time;
    private final double max;

    public Totem(Params p) {
        entity = p.entity("entity", "END_CRYSTAL");
        name = p.text("name", "");
        count = p.integer("count", 1, 1, 8);
        health = p.number("health", 30, 1, 1e6);
        heal = p.number("heal", 0.8, 0, 100) / 100;
        time = Math.max(20, p.ticks("time", 15, 300));
        max = p.number("max-distance", 12, 2, 80);
    }

    @Override
    public void cast(AbilityContext ctx) {
        List<Breakable> all = new ArrayList<>();
        for (int i = 0; entity != null && i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), 4, max);
            Breakable b = at == null ? null : ctx.breakable(at, entity, name, Kit.tough(ctx, health), by ->
                    ctx.sound(ctx.bossAt(), "block.glass.break", 2, 1.1f));
            if (b != null) {
                Cage.crystal(b);
                all.add(b);
            }
        }
        ctx.busy(15);
        ctx.sound(ctx.bossAt(), "block.beacon.activate", 2, 0.8f);
        ctx.repeat(10, time / 10, i -> {
            for (Breakable b : all) {
                if (b.alive()) {
                    ctx.beam(b.entity.getLocation().add(0, 1, 0), ctx.boss().middle(), Kit.SAFE, 1.2);
                    if (i % 2 == 1 && ctx.heal(ctx.fight().ledger.max() * heal) > 0) {
                        ctx.particle("heart", ctx.boss().middle().add(0, 1, 0), 2, 0.4, 0);
                    }
                }
            }
        });
        ctx.later(time + 1, () -> all.forEach(Breakable::remove));
    }
}
