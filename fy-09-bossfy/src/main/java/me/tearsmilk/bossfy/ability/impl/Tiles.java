package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** tiles: the floor is a chessboard, first one colour goes off, then the other. Step over the line in time. */
public final class Tiles implements Ability {

    private final double size;
    private final int rounds;
    private final int warn;
    private final double radius;
    private final Material block;
    private final Blow blow;
    private final String sound;
    private final String particle;

    public Tiles(Params p) {
        size = p.integer("size", 4, 2, 16);
        rounds = p.integer("rounds", 3, 1, 20);
        warn = Math.max(15, p.ticks("warn", 1.6, 30));
        radius = p.number("radius", 18, 4, 64);
        block = p.has("block") ? p.material("block", null) : null;
        blow = new Blow(p, 11, 0);
        sound = p.string("sound", "entity.generic.explode");
        particle = p.string("particle", "explosion");
    }

    private boolean bad(Location at, Location middle, int round) {
        long x = (long) Math.floor((at.getX() - middle.getX()) / size);
        long z = (long) Math.floor((at.getZ() - middle.getZ()) / size);
        return Math.floorMod(x + z + round, 2L) == 0;
    }

    @Override
    public void cast(AbilityContext ctx) {
        Location middle = Kit.middle(ctx);
        middle.setX(Math.floor(middle.getX()));
        middle.setZ(Math.floor(middle.getZ()));
        double far = Math.min(radius, Kit.reach(ctx));
        ctx.busy(rounds * warn);
        ctx.hold(rounds * warn);
        int first = ctx.random().nextInt(2);
        for (int n = 0; n < rounds; n++) {
            int round = first + n;
            ctx.later(1 + n * (warn + 6), () -> round(ctx, middle, far, round));
        }
    }

    private void round(AbilityContext ctx, Location middle, double far, int round) {
        List<Location> points = new ArrayList<>();
        Map<Location, BlockData> blocks = new HashMap<>();
        Area all = Area.circle(middle, far);
        for (Location l : all.fill(1)) {
            Location c = l.clone().add(0.5, 0, 0.5);
            if (ctx.arena().contains(c) && bad(c, middle, round)) {
                points.add(c.add(0, 0.15, 0));
            }
        }
        if (block != null) {
            Puddles.floor(ctx, all, block).forEach((at, data) -> {
                if (bad(at.clone().add(0.5, 0, 0.5), middle, round)) {
                    blocks.put(at, data);
                }
            });
            ctx.blocks(blocks, warn);
        }
        ctx.repeat(4, warn / 4, i -> {
            for (Location l : points) {
                if (ctx.random().nextInt(100) < (block != null ? 5 : 12) + 25 * i * 4 / warn) {
                    ctx.dust(l, ctx.color(), 1);
                }
            }
            if (i % 2 == 0) {
                ctx.sound(middle, "block.note_block.hat", 2, 0.6f + 1.2f * i * 4 / warn);
            }
        });
        ctx.later(warn, () -> {
            ctx.sound(middle, sound, 2, 1);
            points.forEach(l -> {
                if (ctx.random().nextInt(8) == 0) {
                    ctx.particle(particle, l, 1, 0.2, 0);
                }
            });
            for (Player p : ctx.inside(all.height(2, 1.2))) {
                if (bad(p.getLocation(), middle, round)) {
                    blow.hit(ctx, p, null);
                }
            }
        });
    }
}
