package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;

/** rampart: walls or pillars rise for a time. Shapes: ring (with openings), cross, pillars, arc before the boss. */
public final class Rampart implements Ability {

    private final String shape;
    private final int warn;
    private final int time;
    private final int height;
    private final int count;
    private final double radius;
    private final double opening;
    private final Material block;

    public Rampart(Params p) {
        shape = p.choice("shape", "pillars", "ring", "cross", "pillars", "arc");
        warn = Math.max(5, p.ticks("warn", 0.8, 30));
        time = Math.max(20, p.ticks("time", 10, 120));
        height = p.integer("height", 3, 1, 8);
        count = p.integer("count", 5, 1, 24);
        radius = p.number("radius", 8, 2, 40);
        opening = p.number("opening", 3, 2, 12);
        block = p.material("block", "COBBLESTONE");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        Map<Location, BlockData> all = new HashMap<>();
        Location b = Kit.ground(ctx, shape.equals("cross") || shape.equals("ring") ? Kit.middle(ctx) : ctx.bossAt());
        switch (shape) {
            case "pillars":
                all.putAll(pillars(ctx, b, count, 3.5, radius, height, block));
                break;
            case "cross":
                for (double d = opening; d <= radius; d += 1) {
                    for (int i = 0; i < 4; i++) {
                        Vector v = Kit.turned(new Vector(d, 0, 0), i * 90);
                        column(ctx, all, b.clone().add(v), height, block);
                    }
                }
                break;
            default: {
                Player t = ctx.target();
                double middle = t == null || shape.equals("ring") ? ctx.random().nextDouble() * 6.28
                        : Math.atan2(t.getLocation().getZ() - b.getZ(), t.getLocation().getX() - b.getX());
                int n = (int) Math.ceil(radius * 6.3 * 1.5);
                for (int i = 0; i < n; i++) {
                    double a = Math.PI * 2 * i / n;
                    double off = Math.abs(Math.atan2(Math.sin(a - middle), Math.cos(a - middle)));
                    double third = Math.abs(((a - middle) % 2.0944 + 2.0944) % 2.0944 - 1.0472);
                    if (shape.equals("arc") ? off < 0.8 : third * radius > opening / 2) { // three openings in a ring
                        column(ctx, all, b.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius), height, block);
                    }
                }
            }
        }
        ctx.sound(b, "block.piston.extend", 2, 0.6f);
        ctx.repeat(4, warn / 4, i -> all.keySet().forEach(l -> {
            if (ctx.random().nextInt(3) == 0) {
                ctx.particle("large_smoke", l.clone().add(0.5, 0.2, 0.5), 1, 0.2, 0);
            }
        }));
        ctx.later(warn, () -> {
            all.keySet().removeIf(l -> occupied(ctx, l));
            ctx.blocks(all, time);
            ctx.sound(b, "block.stone.place", 2, 0.6f);
        });
    }

    /** Pillars two blocks wide on free places around a point. */
    static Map<Location, BlockData> pillars(AbilityContext ctx, Location around, int count, double min, double max, int height, Material block) {
        Map<Location, BlockData> all = new HashMap<>();
        for (int i = 0; i < count; i++) {
            Location at = ctx.place(around, min, Math.max(min + 1, max));
            if (at != null) {
                for (int k = 0; k < 4; k++) {
                    column(ctx, all, at.clone().add(k % 2, 0, k / 2), height, block);
                }
            }
        }
        return all;
    }

    private static void column(AbilityContext ctx, Map<Location, BlockData> all, Location at, int height, Material block) {
        Location f = ctx.floor(at);
        if (f == null || Math.abs(f.getY() - at.getY()) > 2) {
            return;
        }
        for (int y = 0; y < height; y++) {
            Location l = f.clone().add(0, y + 0.01, 0).getBlock().getLocation();
            if (!l.getBlock().isPassable() || !ctx.arena().contains(l)) {
                return;
            }
            all.put(l, block.createBlockData());
        }
    }

    /** Somebody, the boss or a thing of the fight would be inside this block. */
    static boolean occupied(AbilityContext ctx, Location block) {
        Location c = block.getBlock().getLocation().add(0.5, 0.5, 0.5);
        if (Kit.distance(ctx.bossAt(), c) < ctx.boss().halfWidth() + 0.8) {
            return true;
        }
        for (Player p : ctx.arena().world().getPlayers()) {
            if (ctx.plugin().sched().owns(p) && Kit.distance(p.getLocation(), c) < 1.1 && Math.abs(p.getLocation().getY() + 0.9 - c.getY()) < 1.8) {
                return true;
            }
        }
        return false;
    }
}
