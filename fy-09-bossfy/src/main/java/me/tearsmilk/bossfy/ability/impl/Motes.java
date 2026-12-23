package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.boss.look.Part;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** motes: lights fly to the boss from afar and heal it. A player who stands in the way of one takes it away. */
public final class Motes implements Ability {

    private final int count;
    private final int every;
    private final double speed;
    private final double heal;
    private final double cure;
    private final Blow blow;
    private final Part.Skin skin;

    public Motes(Params p) {
        count = p.integer("count", 6, 1, 60);
        every = Math.max(1, p.ticks("every", 0.8, 20));
        speed = p.number("speed", 0.16, 0.03, 1);
        heal = p.number("heal", 2, 0, 100) / 100;
        cure = p.number("cure", 0, 0, 20);
        blow = new Blow(p, 2, 0);
        skin = Part.Skin.read(p, "GLOWSTONE", "", 0.4);
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(20);
        ctx.repeat(every, count, n -> {
            Location at = ctx.place(ctx.bossAt(), 10, 40);
            if (at != null) {
                at.add(0, 1, 0);
                Part part = Kit.part(ctx, skin, at);
                ctx.sound(at, "entity.experience_orb.pickup", 1.5f, 0.6f);
                fly(ctx, at, part, 0);
            }
        });
    }

    private void fly(AbilityContext ctx, Location at, Part part, int i) {
        ctx.later(1, () -> {
            Location home = ctx.boss().middle();
            home.setY(at.getY());
            Player p = ctx.nearest(at);
            boolean caught = p != null && Kit.near(p, at.clone().subtract(0, 1, 0), 1.1);
            boolean there = Kit.distance(at, home) <= ctx.boss().halfWidth() + 0.4;
            if (caught || there || i > 900) {
                if (part != null) {
                    part.remove();
                }
                if (caught) {
                    ctx.sound(at, "block.glass.break", 1, 1.6f);
                    blow.hit(ctx, p, null);
                    if (cure > 0 && ctx.fight().canTarget(p)) {
                        p.setHealth(Math.min(p.getHealth() + cure, Math.max(p.getHealth(), Compat.attribute(p, "MAX_HEALTH"))));
                    }
                } else if (there) {
                    ctx.heal(ctx.fight().ledger.max() * heal);
                    ctx.sound(at, "entity.player.levelup", 1, 0.7f);
                    ctx.particle("heart", ctx.boss().middle(), 3, 0.5, 0);
                }
                return;
            }
            at.add(Kit.flat(at, home).multiply(speed));
            if (i % 3 == 0) {
                ctx.dust(at, ctx.color(), 3);
                if (part != null) {
                    at.setYaw(i * 6 % 360);
                    part.move(at);
                }
            }
            fly(ctx, at, part, i + 1);
        });
    }
}
