package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.boss.look.Part;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** disc: thrown away and coming back to the boss, it cuts on both ways. */
public final class Disc implements Ability {

    private final int count;
    private final double angle;
    private final double distance;
    private final double speed;
    private final double size;
    private final int warn;
    private final Blow blow;
    private final Part.Skin skin;
    private final String sound;

    public Disc(Params p) {
        count = p.integer("count", 1, 1, 12);
        angle = p.number("angle", 30, 0, 180);
        distance = p.number("distance", 14, 3, 60);
        speed = p.number("speed", 0.7, 0.1, 3);
        size = p.number("size", 1, 0.3, 5);
        warn = Math.max(10, p.ticks("warn", 0.9, 30));
        blow = new Blow(p, 9, 0.4);
        skin = Part.Skin.read(p, "", "IRON_AXE", 1.4);
        sound = p.string("sound", "item.trident.throw");
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        ctx.busy(warn);
        ctx.hold(warn);
        ctx.boss().face(target.getLocation());
        Vector way = Kit.flat(ctx.bossAt(), target.getLocation());
        for (int n = 0; n < count; n++) {
            Vector v = Kit.turned(way, (n - (count - 1) / 2D) * angle);
            ctx.repeat(4, warn / 4, i -> {
                Location from = start(ctx);
                ctx.beam(from, from.clone().add(v.clone().multiply(distance)), ctx.color(), 1);
            });
            ctx.later(warn, () -> fly(ctx, v));
        }
        ctx.later(warn, () -> ctx.sound(ctx.bossAt(), sound, 2, 0.7f));
    }

    private static Location start(AbilityContext ctx) {
        return Kit.ground(ctx, ctx.bossAt()).add(0, 1, 0);
    }

    private void fly(AbilityContext ctx, Vector v) {
        Location at = start(ctx);
        Part part = Kit.part(ctx, skin, at);
        int out = (int) Math.ceil(distance / speed);
        Map<UUID, Long> last = new HashMap<>();
        boolean[] back = {false};
        boolean[] done = {false};
        ctx.repeat(1, out * 4, i -> {
            if (done[0]) {
                return;
            }
            if (!back[0]) {
                Location next = at.clone().add(v.clone().multiply(speed));
                if (i >= out || !ctx.arena().contains(next) || !next.getBlock().isPassable()) {
                    back[0] = true;
                } else {
                    at.add(v.clone().multiply(speed));
                }
            } else {
                Location home = start(ctx);
                if (at.distance(home) <= speed + 0.5) {
                    done[0] = true;
                    if (part != null) {
                        part.remove();
                    }
                    return;
                }
                at.add(home.toVector().subtract(at.toVector()).normalize().multiply(speed));
            }
            at.setYaw(i * 40 % 360);
            if (part != null && i % 2 == 0) {
                part.move(at);
            }
            ctx.dust(at, ctx.color(), 1);
            for (Player p : ctx.targets()) {
                if (Kit.near(p, at.clone().subtract(0, 1, 0), size + 0.3) && ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) > 12) {
                    last.put(p.getUniqueId(), ctx.tick());
                    blow.hit(ctx, p, at);
                }
            }
        });
        ctx.later(out * 4 + 1, () -> {
            if (part != null) {
                part.remove();
            }
        });
    }
}
