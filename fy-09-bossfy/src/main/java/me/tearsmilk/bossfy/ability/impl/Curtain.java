package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.arena.Cuboid;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** curtain: a wall crosses the whole arena. It has a gap to run through; a low one can be jumped over. */
public final class Curtain implements Ability {

    private final int count;
    private final int every;
    private final int warn;
    private final double speed;
    private final double gap;
    private final int gaps;
    private final boolean low;
    private final Blow blow;
    private final String sound;

    public Curtain(Params p) {
        count = p.integer("count", 1, 1, 12);
        every = Math.max(10, p.ticks("every", 2.5, 30));
        warn = Math.max(20, p.ticks("warn", 1.5, 30));
        speed = p.number("speed", 0.35, 0.05, 1.5);
        gap = p.number("gap", 4, 0, 30);
        gaps = p.integer("gaps", 2, 0, 8);
        low = p.flag("low", false);
        blow = new Blow(p, 11, 0.8);
        sound = p.string("sound", "entity.blaze.ambient");
        if (!low && (gaps == 0 || gap < 1.5)) {
            p.problem("a high wall needs 'gaps' of at least 1.5 blocks, nobody could get through");
        }
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + (count - 1) * every);
        for (int i = 0; i < count; i++) {
            int turn = ctx.random().nextInt(4);
            ctx.later(1 + i * every, () -> sweep(ctx, turn));
        }
    }

    private void sweep(AbilityContext ctx, int side) {
        Cuboid box = ctx.arena().box;
        boolean alongX = side < 2; // the wall moves along x
        boolean back = side % 2 == 1;
        Location middle = Kit.middle(ctx);
        double[] way = alongX ? Kit.part(box.minX, box.maxX + 1, middle.getX()) : Kit.part(box.minZ, box.maxZ + 1, middle.getZ());
        double[] across = alongX ? Kit.part(box.minZ, box.maxZ + 1, middle.getZ()) : Kit.part(box.minX, box.maxX + 1, middle.getX());
        double from = way[0];
        double to = way[1];
        double wideFrom = across[0];
        double wide = across[1] - wideFrom;
        double y = middle.getY();
        double[] holes = new double[gaps];
        for (int g = 0; g < gaps; g++) { // one in every part of the wall, so there is always one near
            double part = wide / gaps;
            holes[g] = part * g + gap / 2 + ctx.random().nextDouble() * Math.max(0, part - gap);
        }
        double start = back ? to - 0.5 : from + 0.5;
        ctx.repeat(4, warn / 4, i -> {
            draw(ctx, alongX, start, wideFrom, wide, y, holes);
            if (i % 2 == 0) {
                ctx.sound(at(ctx, alongX, start, wideFrom + wide / 2, y), "block.note_block.basedrum", 2, 0.7f + i * 0.05f);
            }
        });
        Set<UUID> touched = new HashSet<>();
        ctx.later(warn, () -> ctx.repeat(1, (int) Math.ceil((to - from) / speed), i -> {
            double now = start + (back ? -1 : 1) * i * speed;
            if (i % 2 == 0) {
                draw(ctx, alongX, now, wideFrom, wide, y, holes);
            }
            if (i % 15 == 0) {
                ctx.sound(at(ctx, alongX, now, wideFrom + wide / 2, y), sound, 2, 0.8f);
            }
            for (Player p : ctx.targets()) {
                Location l = p.getLocation();
                double along = alongX ? l.getX() : l.getZ();
                double cross = (alongX ? l.getZ() : l.getX()) - wideFrom;
                if (cross >= 0 && cross <= wide && Math.abs(along - now) <= speed / 2 + 0.4 && !free(cross, holes, 0.3) && (!low || Kit.lift(ctx, p) < 0.45) && touched.add(p.getUniqueId())) {
                    blow.hit(ctx, p, at(ctx, alongX, now - (back ? -1 : 1), wideFrom + cross, y));
                }
            }
        }));
    }

    private boolean free(double cross, double[] holes, double mercy) {
        for (double h : holes) {
            if (Math.abs(cross - h) <= gap / 2 + mercy) {
                return true;
            }
        }
        return false;
    }

    private static Location at(AbilityContext ctx, boolean alongX, double along, double cross, double y) {
        return new Location(ctx.bossAt().getWorld(), alongX ? along : cross, y, alongX ? cross : along);
    }

    private void draw(AbilityContext ctx, boolean alongX, double along, double wideFrom, double wide, double y, double[] holes) {
        for (double c = 0.25; c < wide; c += 0.8) {
            if (!free(c, holes, 0)) {
                for (double up = 0.2; up < (low ? 0.6 : 2.4); up += 0.9) {
                    ctx.dust(at(ctx, alongX, along, wideFrom + c, y + up), ctx.color(), 1);
                }
            }
        }
        for (double h : holes) {
            ctx.dust(at(ctx, alongX, along, wideFrom + h, y + 0.2), Kit.SAFE, 2);
        }
    }
}
