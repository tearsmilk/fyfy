package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** volley: after a short aiming several shots fly one after another. */
public final class Volley implements Ability {

    private final int shots;
    private final int every;
    private final int warn;
    private final double spread;
    private final double speed;
    private final double gravity;
    private final double size;
    private final double homing;
    private final int life;
    private final Blow blow;
    private final String sound;

    public Volley(Params p) {
        shots = p.integer("shots", 5, 1, 100);
        every = Math.max(1, p.ticks("every", 0.3, 10));
        warn = Math.max(5, p.ticks("warn", 1, 30));
        spread = p.number("spread", 4, 0, 90);
        speed = p.number("speed", 0.9, 0.1, 4);
        gravity = p.number("gravity", 0, 0, 0.2);
        size = p.number("size", 0.4, 0.1, 4);
        homing = p.number("homing", 0, 0, 1);
        life = Math.max(1, p.ticks("life", 3, 30));
        blow = new Blow(p, 5, 0.2);
        sound = p.string("sound", "entity.blaze.shoot");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + shots * every);
        ctx.hold(warn + shots * every);
        ctx.repeat(5, Math.max(1, warn / 5), i -> {
            Player p = ctx.target();
            if (p != null) { // the line of aim is the warning
                ctx.boss().face(p.getLocation());
                ctx.beam(ctx.boss().middle(), p.getLocation().add(0, 1, 0), ctx.color(), 1);
                ctx.sound(ctx.bossAt(), "block.note_block.hat", 1, 0.8f + i * 0.1f);
            }
        });
        ctx.later(warn, () -> ctx.repeat(every, shots, i -> {
            Player p = ctx.target();
            if (p == null) {
                return;
            }
            ctx.boss().face(p.getLocation());
            Location from = ctx.boss().middle();
            Vector v = p.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
            v.rotateAroundY(Math.toRadians((ctx.random().nextDouble() * 2 - 1) * spread));
            ctx.sound(from, sound, 1, 1);
            ctx.bolt(from, v, speed, gravity, size, homing, life, ctx.color(), hit ->
                    blow.hit(ctx, hit, ctx.bossAt()), null);
        }));
    }
}
