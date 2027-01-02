package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;

/** plating: plates of armour. Every hit, weak or strong, breaks one; until the last is gone it takes almost nothing. */
public final class Plating implements Ability {

    private final int plates;
    private final double taken;
    private final String only;
    private final int time;
    private final int stun;
    private final double exposed;

    public Plating(Params p) {
        plates = p.integer("plates", 8, 1, 200);
        taken = p.number("taken", 10, 0, 100) / 100;
        only = p.choice("only", "all", "all", "melee", "ranged");
        time = Math.max(40, p.ticks("time", 30, 600));
        stun = p.ticks("stun", 3, 60);
        exposed = p.number("exposed", 1.5, 1, 10);
    }

    @Override
    public void cast(AbilityContext ctx) {
        int[] left = {(int) Math.round(Kit.tough(ctx, plates))};
        int all = left[0];
        ctx.busy(10);
        ctx.sound(ctx.bossAt(), "item.armor.equip_iron", 2, 0.6f);
        ctx.filter(hit -> {
            if (left[0] <= 0) {
                return;
            }
            hit.damage *= taken;
            if (only.equals("all") || only.equals("melee") == hit.melee) {
                left[0]--;
                ctx.sound(ctx.bossAt(), "entity.item.break", 1.5f, 0.7f + 0.8f * left[0] / all);
                ctx.particle("crit", ctx.boss().middle(), 10, 0.4, 0.3);
                if (left[0] == 0) {
                    ctx.later(1, () -> Kit.expose(ctx, stun, exposed));
                }
            }
        });
        ctx.repeat(5, time / 5, i -> {
            for (int n = 0; n < Math.min(24, left[0]); n++) {
                double a = Math.PI * 2 * n / Math.min(24, all) + i * 0.15;
                double r = ctx.boss().halfWidth() + 0.6;
                Location l = ctx.bossAt().add(Math.cos(a) * r, 0.6 + n % 3 * 0.6, Math.sin(a) * r);
                ctx.dust(l, new int[] {200, 208, 216}, 1);
            }
        });
        ctx.later(time, () -> left[0] = 0);
    }
}
