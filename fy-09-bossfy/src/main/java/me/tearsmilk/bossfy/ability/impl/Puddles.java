package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Places on the floor that hurt whoever stands in them. Shared by pools and trail. */
final class Puddles {

    private static final class Spot {
        Area area;
        long until;
    }

    private final AbilityContext ctx;
    private final Blow blow;
    private final int every;
    private final Material block;
    private final List<Spot> spots = new ArrayList<>();
    private final Map<UUID, Long> last = new HashMap<>();

    Puddles(AbilityContext ctx, Blow blow, int every, Material block) {
        this.ctx = ctx;
        this.blow = blow;
        this.every = every;
        this.block = block;
    }

    void add(Location at, double radius, int time) {
        Spot s = new Spot();
        s.area = Area.circle(at, radius);
        s.until = ctx.tick() + time;
        spots.add(s);
        if (block != null) {
            ctx.blocks(floor(ctx, s.area, block), time);
        }
    }

    /** The full blocks under an area, changed for a time. */
    static Map<Location, BlockData> floor(AbilityContext ctx, Area area, Material to) {
        Map<Location, BlockData> out = new HashMap<>();
        for (Location l : area.fill(1)) {
            Location f = ctx.floor(l);
            Block b = f == null ? null : f.clone().subtract(0, 0.5, 0).getBlock();
            if (b != null && b.getType().isOccluding() && Math.abs(f.getY() - area.center.getY()) < 2) {
                out.put(b.getLocation(), to.createBlockData());
            }
        }
        return out;
    }

    /** Every two ticks. */
    void tick(int i) {
        spots.removeIf(s -> s.until <= ctx.tick());
        for (Spot s : spots) {
            if (i % 4 == 0) {
                s.area.outline(1.1).forEach(l -> ctx.dust(l.add(0, 0.15, 0), ctx.color(), 1));
                s.area.fill(1.8).forEach(l -> {
                    if (ctx.random().nextInt(3) == 0) {
                        ctx.dust(l.add(0, 0.15, 0), ctx.color(), 1);
                    }
                });
            }
            for (Player p : ctx.inside(s.area)) {
                if (Kit.lift(ctx, p) < 0.6 && ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) >= every) {
                    last.put(p.getUniqueId(), ctx.tick());
                    blow.hit(ctx, p, null);
                }
            }
        }
    }
}
