package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** spiral: the boss throws shots in turning rows, not aimed at anybody. Walk between the rows. */
public final class Spiral implements Ability {

    private final int arms;
    private final int shots;
    private final int every;
    private final int warn;
    private final double turn;
    private final double speed;
    private final double size;
    private final int life;
    private final boolean waver;
    private final Blow blow;
    private final String sound;

    public Spiral(Params p) {
        arms = p.integer("arms", 3, 1, 24);
        shots = p.integer("shots", 30, 1, 200);
        every = Math.max(2, p.ticks("every", 0.2, 10));
        warn = Math.max(10, p.ticks("warn", 1, 30));
        turn = p.number("turn", 13, -180, 180);
        speed = p.number("speed", 0.35, 0.05, 2);
        size = p.number("size", 0.3, 0.1, 3);
        life = Math.max(5, p.ticks("life", 2.5, 20));
        waver = p.flag("waver", false);
        blow = new Blow(p, 6, 0.3);
        sound = p.string("sound", "entity.shulker.shoot");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + shots * every);
        ctx.hold(warn + shots * every);
        double start = ctx.random().nextInt(360);
        ctx.repeat(4, warn / 4, i -> {
            for (int a = 0; a < arms; a++) {
                Vector v = Kit.turned(new Vector(1, 0, 0), start + 360D * a / arms);
                ctx.beam(from(ctx, v), from(ctx, v).add(v.clone().multiply(3)), ctx.color(), 0.5);
            }
            ctx.sound(ctx.bossAt(), "block.note_block.pling", 1, 0.7f + i * 0.08f);
        });
        Map<UUID, Long> last = new HashMap<>(); // one row of shots is one hit
        ctx.later(warn, () -> ctx.repeat(every, shots, i -> {
            double angle = start + (waver ? Math.sin(i * 0.25) * turn * 4 : turn * i);
            if (i % 2 == 0) {
                ctx.sound(ctx.bossAt(), sound, 0.8f, 1.2f);
            }
            for (int a = 0; a < arms; a++) {
                Vector v = Kit.turned(new Vector(1, 0, 0), angle + 360D * a / arms);
                Location at = from(ctx, v);
                ctx.bolt(at, v, speed, 0, size, 0, life, ctx.color(), p -> {
                    if (ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) >= 8) {
                        last.put(p.getUniqueId(), ctx.tick());
                        blow.hit(ctx, p, at);
                    }
                }, null);
            }
        }));
    }

    private static Location from(AbilityContext ctx, Vector v) {
        return Kit.ground(ctx, ctx.bossAt()).add(0, 1, 0).add(v.clone().multiply(ctx.boss().halfWidth()));
    }
}
