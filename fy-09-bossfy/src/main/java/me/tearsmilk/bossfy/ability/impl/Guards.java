package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;

/** guards: mobs come to help. While shield is on, the boss cannot be hurt until all of them are dead. */
public final class Guards implements Ability {

    private final EntityType entity;
    private final String name;
    private final int count;
    private final double health;
    private final double damage;
    private final int warn;
    private final boolean shield;
    private final String hand;

    public Guards(Params p) {
        entity = p.entity("entity", "ZOMBIE");
        name = p.text("name", "");
        count = p.integer("count", 3, 1, 30);
        health = p.number("health", 20, 1, 1024);
        damage = p.number("damage", 3, 0, 1000);
        warn = Math.max(1, p.ticks("warn", 1, 30));
        shield = p.flag("shield", false);
        hand = p.string("hand", "");
    }

    @Override
    public void cast(AbilityContext ctx) {
        if (entity == null || !ctx.guards().isEmpty()) {
            return;
        }
        ctx.busy(warn);
        ctx.sound(ctx.bossAt(), "entity.evoker.prepare_summon", 2, 1);
        for (int i = 0; i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), 3, 10);
            if (at == null) {
                return;
            }
            ctx.repeat(4, warn / 4, n -> ctx.particle("large_smoke", at, 6, 0.3, 0.02));
            ctx.later(warn, () -> {
                LivingEntity g = ctx.guard(at, entity, name, health, damage);
                if (g != null && g.getEquipment() != null && !hand.isEmpty()) {
                    g.getEquipment().setItemInMainHand(Items.parse(hand));
                }
            });
        }
        if (shield) {
            ctx.later(warn + 1, () -> {
                ctx.filter(hit -> {
                    if (!ctx.guards().isEmpty()) {
                        hit.damage = 0;
                        ctx.particle("enchanted_hit", ctx.boss().middle(), 8, 0.4, 0.1);
                        ctx.sound(ctx.bossAt(), "item.shield.block", 1, 1);
                    }
                });
                watch(ctx);
            });
        }
    }

    private void watch(AbilityContext ctx) {
        ctx.later(10, () -> {
            if (ctx.guards().isEmpty()) {
                ctx.sound(ctx.bossAt(), "block.glass.break", 2, 0.8f);
                ctx.close();
            } else {
                Area.ring(ctx.boss().middle(), ctx.boss().halfWidth() + 0.5, ctx.boss().halfWidth() + 0.6).outline(0.5)
                        .forEach(l -> ctx.dust(l, ctx.color(), 1));
                watch(ctx);
            }
        });
    }
}
