package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.util.Vector;

/** burrow: the boss is gone and cannot be hurt, a trace runs after the target; where it stops, the boss breaks out. */
public final class Burrow implements Ability {

    private final int time;
    private final int warn;
    private final int times;
    private final double speed;
    private final double radius;
    private final Blow blow;
    private final String sound;
    private final String particle;

    public Burrow(Params p) {
        time = Math.max(10, p.ticks("time", 3, 60));
        warn = Math.max(10, p.ticks("warn", 0.9, 30));
        times = p.integer("times", 1, 1, 10);
        speed = p.number("speed", 0.3, 0.05, 2);
        radius = p.number("radius", 3.5, 1, 20);
        blow = new Blow(p, 13, 1.2);
        sound = p.string("sound", "entity.generic.explode");
        particle = p.string("particle", "poof");
    }

    @Override
    public void cast(AbilityContext ctx) {
        int all = times * (time + warn);
        ctx.busy(all);
        ctx.hold(all);
        Hidden hidden = new Hidden(ctx);
        ctx.onClose(hidden::show);
        boolean[] under = {true};
        ctx.filter(hit -> hit.damage = under[0] ? 0 : hit.damage);
        hidden.hide();
        ctx.sound(ctx.bossAt(), "block.gravel.break", 2, 0.6f);
        hunt(ctx, 1, Kit.ground(ctx, ctx.bossAt()), under, hidden);
    }

    private void hunt(AbilityContext ctx, int n, Location start, boolean[] under, Hidden hidden) {
        Location[] at = {start.clone()};
        ctx.repeat(1, time, i -> {
            Player p = ctx.target();
            if (p != null && Kit.distance(at[0], p.getLocation()) > speed) {
                Vector v = Kit.flat(at[0], p.getLocation()).multiply(speed);
                Location next = ctx.floor(ctx.clamp(at[0].clone().add(v).add(0, 0.6, 0), 1));
                at[0] = next == null ? at[0] : next;
            }
            if (i % 2 == 0) {
                ctx.particle(particle, at[0].clone().add(0, 0.1, 0), 3, 0.3, 0.02);
                ctx.dust(at[0].clone().add(0, 0.2, 0), ctx.color(), 3);
            }
            if (i % 8 == 0) {
                ctx.sound(at[0], "block.gravel.step", 2, 0.5f);
            }
        });
        ctx.later(time, () -> {
            Area area = Area.circle(at[0], radius);
            ctx.warn(area, warn, () -> {
                ctx.boss().teleport(at[0]);
                Kit.burst(ctx, area, "explosion", sound);
                blow.hit(ctx, area);
                if (n < times) {
                    hunt(ctx, n + 1, at[0], under, hidden);
                } else {
                    under[0] = false;
                    hidden.show();
                }
            });
        });
    }

    /** The body unseen: what it wears would still be drawn, so that is taken off and put on again. */
    static final class Hidden {
        private final AbilityContext ctx;
        private boolean on;

        Hidden(AbilityContext ctx) {
            this.ctx = ctx;
        }

        void hide() {
            LivingEntity e = ctx.boss().entity();
            on = true;
            e.setInvisible(true);
            e.setCustomNameVisible(false);
            if (e.getEquipment() != null) {
                e.getEquipment().clear();
            }
        }

        void show() {
            LivingEntity e = ctx.boss().entity();
            if (!on || e == null) {
                return;
            }
            on = false;
            e.setInvisible(false);
            e.setCustomNameVisible(true);
            EntityEquipment q = e.getEquipment();
            if (q != null) {
                Clones.wear(ctx.fight().type, q);
            }
        }
    }
}
