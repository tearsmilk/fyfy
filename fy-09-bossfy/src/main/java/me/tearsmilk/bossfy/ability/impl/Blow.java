package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/** What a player gets who was touched. Settings: damage, push, effect, effect-time, effect-level, fire. */
final class Blow {

    final double damage;
    private final double push;
    private final String effect;
    private final int effectTicks;
    private final int effectLevel;
    private final int fire;

    Blow(Params p, double damage, double push) {
        this.damage = p.number("damage", damage, 0, 10000);
        this.push = p.number("push", push, 0, 3.5);
        effect = p.string("effect", "");
        if (!effect.isEmpty() && Compat.effect("slowness") != null && Compat.effect(effect) == null) {
            p.problem("'effect': this server has no effect '" + effect + "'");
        }
        effectTicks = p.ticks("effect-time", 3, 300);
        effectLevel = p.integer("effect-level", 1, 1, 10);
        fire = p.ticks("fire", 0, 60);
    }

    /** @param from pushed away from here, null = no push. Without damage the rest still works. */
    void hit(AbilityContext ctx, Player p, Location from) {
        hit(ctx, p, from, damage);
    }

    void hit(AbilityContext ctx, Player p, Location from, double amount) {
        if (amount > 0 && !ctx.damage(p, amount, from == null ? 0 : push, from)) {
            return;
        }
        if (!effect.isEmpty()) {
            ctx.effect(p, effect, effectTicks, effectLevel);
        }
        if (fire > 0) {
            ctx.ignite(p, fire);
        }
    }

    List<Player> hit(AbilityContext ctx, Area area) {
        List<Player> all = ctx.inside(area);
        all.forEach(p -> hit(ctx, p, area.center));
        return all;
    }
}
