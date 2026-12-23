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

/** saws: blades run over the floor and turn back at the walls. */
public final class Saws implements Ability {

    private final int count;
    private final int time;
    private final int warn;
    private final double speed;
    private final double radius;
    private final Blow blow;
    private final Part.Skin skin;
    private final String sound;

    public Saws(Params p) {
        count = p.integer("count", 3, 1, 12);
        time = Math.max(20, p.ticks("time", 10, 120));
        warn = Math.max(10, p.ticks("warn", 1, 30));
        speed = p.number("speed", 0.4, 0.05, 2);
        radius = p.number("radius", 1, 0.3, 5);
        blow = new Blow(p, 8, 0.7);
        skin = Part.Skin.read(p, "STONECUTTER", "", 1.4);
        sound = p.string("sound", "block.grindstone.use");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        double start = ctx.random().nextInt(360);
        ctx.sound(ctx.bossAt(), sound, 2, 0.7f);
        Map<UUID, Long> last = new HashMap<>(); // two blades at once are one hit
        for (int n = 0; n < count; n++) {
            Vector v = Kit.turned(new Vector(1, 0, 0), start + 360D * n / count);
            Location at = Kit.ground(ctx, ctx.bossAt()).add(v.clone().multiply(ctx.boss().halfWidth() + 0.5)).add(0, 0.6, 0);
            ctx.repeat(4, warn / 4, i -> ctx.beam(at, at.clone().add(v.clone().multiply(8)), ctx.color(), 0.9));
            ctx.later(warn, () -> run(ctx, at, v, last));
        }
    }

    private void run(AbilityContext ctx, Location at, Vector v, Map<UUID, Long> last) {
        Part part = Kit.part(ctx, skin, at);
        ctx.repeat(1, time, i -> {
            if (blocked(ctx, at.clone().add(v.getX() * (speed + 0.5), 0, 0))) {
                v.setX(-v.getX());
            }
            if (blocked(ctx, at.clone().add(0, 0, v.getZ() * (speed + 0.5)))) {
                v.setZ(-v.getZ());
            }
            Location next = at.clone().add(v.clone().multiply(speed));
            if (!blocked(ctx, next)) {
                at.setX(next.getX());
                at.setZ(next.getZ());
            }
            at.setYaw(i * 35 % 360);
            if (i % 2 == 0) {
                if (part != null) {
                    part.move(at);
                }
                ctx.dust(at, ctx.color(), 2);
            }
            if (i % 12 == 0) {
                ctx.sound(at, sound, 0.8f, 1.5f);
            }
            for (Player p : ctx.targets()) {
                if (Kit.near(p, at.clone().subtract(0, 0.6, 0), radius + 0.3) && ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) > 15) {
                    last.put(p.getUniqueId(), ctx.tick());
                    blow.hit(ctx, p, at);
                }
            }
        });
        ctx.later(time + 1, () -> {
            if (part != null) {
                part.remove();
            }
        });
    }

    private static boolean blocked(AbilityContext ctx, Location l) {
        return !ctx.arena().contains(l) || !l.getBlock().isPassable();
    }
}
