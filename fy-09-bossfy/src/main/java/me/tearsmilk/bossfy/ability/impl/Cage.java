package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;

/** cage: walls grow around the target with a lock inside. Break the lock in time, otherwise the cage bursts. */
public final class Cage implements Ability {

    private final int time;
    private final int warn;
    private final double health;
    private final Material block;
    private final EntityType lock;
    private final String name;
    private final Blow blow;

    public Cage(Params p) {
        time = Math.max(20, p.ticks("time", 6, 60));
        warn = Math.max(10, p.ticks("warn", 1, 30));
        health = p.number("health", 25, 1, 1e6);
        block = p.material("block", "IRON_BARS");
        lock = p.entity("lock", "END_CRYSTAL");
        name = p.text("name", "");
        blow = new Blow(p, 14, 0);
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player target = ctx.target();
        if (target == null || lock == null) {
            return;
        }
        ctx.busy(warn);
        Location f = Kit.ground(ctx, target.getLocation());
        Location middle = new Location(f.getWorld(), f.getBlockX() + 0.5, f.getY(), f.getBlockZ() + 0.5);
        ctx.sound(middle, "block.iron_door.close", 1.5f, 0.6f);
        ctx.warn(Area.circle(middle, 2.6), warn, () -> {
            if (!Kit.near(target, middle, 2.4) || !ctx.fight().canTarget(target)) {
                return; // he got away
            }
            if (Kit.distance(target.getLocation(), middle) > 1.1) {
                ctx.teleport(target, middle);
            }
            Map<Location, BlockData> walls = walls(ctx, middle);
            ctx.blocks(walls, time + 10);
            ctx.onClose(() -> ctx.restore(walls.keySet()));
            boolean[] free = {false};
            Breakable b = ctx.breakable(middle.clone().add(1, 0, 1), lock, name, Kit.tough(ctx, health), by -> {
                free[0] = true;
                ctx.restore(walls.keySet());
                ctx.sound(middle, "block.anvil.destroy", 1.5f, 1);
            });
            if (b == null) {
                ctx.restore(walls.keySet());
                return;
            }
            crystal(b);
            ctx.repeat(10, time / 10, i -> {
                if (!free[0]) {
                    ctx.sound(middle, "block.note_block.bit", 1, 0.6f + 1.2f * i / (time / 10f));
                }
            });
            ctx.later(time, () -> {
                if (!free[0]) {
                    b.remove();
                    ctx.restore(walls.keySet());
                    ctx.particle("explosion", middle.clone().add(0, 1, 0), 4, 0.8, 0);
                    ctx.sound(middle, "entity.generic.explode", 1.5f, 1.2f);
                    for (Player p : ctx.targets()) {
                        if (Kit.near(p, middle, 2.2)) {
                            blow.hit(ctx, p, middle);
                        }
                    }
                }
            });
        });
    }

    static void crystal(Breakable b) {
        if (b.entity instanceof org.bukkit.entity.EnderCrystal) {
            ((org.bukkit.entity.EnderCrystal) b.entity).setShowingBottom(false);
        }
    }

    private Map<Location, BlockData> walls(AbilityContext ctx, Location middle) {
        Map<Location, BlockData> out = new HashMap<>();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (Math.max(Math.abs(x), Math.abs(z)) != 2) {
                    continue;
                }
                BlockData data = block.createBlockData();
                if (data instanceof MultipleFacing) { // bars do not join by themselves without physics
                    MultipleFacing m = (MultipleFacing) data;
                    face(m, BlockFace.EAST, Math.abs(z) == 2 && x < 2);
                    face(m, BlockFace.WEST, Math.abs(z) == 2 && x > -2);
                    face(m, BlockFace.SOUTH, Math.abs(x) == 2 && z < 2);
                    face(m, BlockFace.NORTH, Math.abs(x) == 2 && z > -2);
                }
                for (int y = 0; y < 3; y++) {
                    Location l = middle.clone().add(x, y, z);
                    if (l.getBlock().isPassable() && !Rampart.occupied(ctx, l)) {
                        out.put(l, data);
                    }
                }
            }
        }
        return out;
    }

    private static void face(MultipleFacing m, BlockFace f, boolean on) {
        if (m.getAllowedFaces().contains(f)) {
            m.setFace(f, on);
        }
    }
}
