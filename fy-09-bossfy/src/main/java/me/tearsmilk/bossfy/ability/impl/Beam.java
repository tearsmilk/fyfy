package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** beam: rays from the boss. They turn, or follow the target slower than he can run. Blocks stop them. */
public final class Beam implements Ability {

    private final int beams;
    private final double length;
    private final double width;
    private final double turn;
    private final boolean follow;
    private final boolean low;
    private final int warn;
    private final int time;
    private final int every;
    private final Blow blow;
    private final String sound;

    public Beam(Params p) {
        beams = p.integer("beams", 1, 1, 12);
        length = p.number("length", 16, 2, 60);
        width = p.number("width", 1, 0.2, 6);
        turn = p.number("turn", 50, 0, 360);
        follow = p.choice("mode", "spin", "spin", "follow").equals("follow");
        low = p.flag("low", false);
        warn = Math.max(10, p.ticks("warn", 1.2, 30));
        time = Math.max(5, p.ticks("time", 4, 60));
        every = Math.max(2, p.ticks("every", 0.5, 10));
        blow = new Blow(p, 7, 0.3);
        sound = p.string("sound", "block.beacon.ambient");
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        ctx.busy(warn + time);
        ctx.hold(warn + time);
        boolean left = ctx.random().nextBoolean();
        // it never starts on the target: he sees where it comes from
        Vector[] way = {Kit.turned(Kit.flat(ctx.bossAt(), target.getLocation()), follow ? (left ? 35 : -35) : 180D / beams)};
        Map<UUID, Long> last = new HashMap<>();
        ctx.repeat(4, warn / 4, i -> {
            draw(ctx, way[0], 1.6, false);
            ctx.sound(ctx.bossAt(), "block.note_block.pling", 1, 0.6f + i * 0.08f);
        });
        ctx.later(warn, () -> ctx.repeat(1, time, i -> {
            double step = turn / 20;
            if (follow) {
                Player p = ctx.target();
                if (p != null) {
                    Vector to = Kit.flat(ctx.bossAt(), p.getLocation());
                    double off = Math.toDegrees(Math.atan2(way[0].getZ() * to.getX() - way[0].getX() * to.getZ(), way[0].dot(to)));
                    step = Math.max(-step, Math.min(step, off));
                }
            } else if (left) {
                step = -step;
            }
            way[0] = Kit.turned(way[0], step);
            if (i % 2 == 0) {
                draw(ctx, way[0], 0.6, true);
            }
            if (i % 10 == 0) {
                ctx.sound(ctx.bossAt(), sound, 1.5f, 1.4f);
                ctx.boss().face(ctx.bossAt().add(way[0]));
            }
            Location from = eye(ctx);
            for (int b = 0; b < beams; b++) {
                Vector v = Kit.turned(way[0], 360D * b / beams);
                double far = Kit.sight(from, v, length);
                for (Player p : ctx.targets()) {
                    Vector to = p.getLocation().toVector().subtract(from.toVector());
                    double along = to.getX() * v.getX() + to.getZ() * v.getZ();
                    double off = Math.abs(to.getX() * v.getZ() - to.getZ() * v.getX());
                    boolean touched = along >= 0 && along <= far + 0.3 && off <= width / 2 + 0.3
                            && (low ? Kit.lift(ctx, p) < 0.45 && Math.abs(to.getY()) < 3 : to.getY() < 0.6 && to.getY() > -2.2);
                    if (touched && ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) >= every) {
                        last.put(p.getUniqueId(), ctx.tick());
                        blow.hit(ctx, p, from);
                    }
                }
            }
        }));
    }

    private Location eye(AbilityContext ctx) {
        return Kit.ground(ctx, ctx.bossAt()).add(0, low ? 0.3 : 1.2, 0);
    }

    private void draw(AbilityContext ctx, Vector way, double step, boolean full) {
        Location from = eye(ctx);
        for (int b = 0; b < beams; b++) {
            Vector v = Kit.turned(way, 360D * b / beams);
            Location to = from.clone().add(v.clone().multiply(Kit.sight(from, v, length)));
            ctx.beam(from, to, full ? ctx.color() : new int[] {255, 255, 255}, step);
        }
    }
}
