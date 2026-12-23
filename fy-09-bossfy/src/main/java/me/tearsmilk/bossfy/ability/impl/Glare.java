package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;

/** glare: whoever the boss can see at the end is hit. Pillars rise as cover; hide behind one. */
public final class Glare implements Ability {

    private final int warn;
    private final int cover;
    private final int stay;
    private final Material block;
    private final double range;
    private final Blow blow;
    private final String sound;

    public Glare(Params p) {
        warn = Math.max(30, p.ticks("warn", 4, 60));
        cover = p.integer("cover", 4, 0, 20);
        stay = p.ticks("stay", 1.5, 60);
        block = p.material("block", "OBSIDIAN");
        range = p.number("range", 60, 3, 100);
        blow = new Blow(p, 20, 0);
        sound = p.string("sound", "entity.wither.shoot");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        ctx.hold(warn + 5);
        Location from = Kit.ground(ctx, ctx.bossAt()).add(0, 1.4, 0);
        Map<Location, BlockData> all = cover == 0 ? new HashMap<>() : Rampart.pillars(ctx, ctx.bossAt(), cover, 4, 10, 3, block);
        all.keySet().removeIf(l -> Rampart.occupied(ctx, l));
        ctx.blocks(all, warn + stay);
        ctx.sound(from, "block.beacon.activate", 2, 0.5f);
        ctx.repeat(4, warn / 4, i -> {
            double progress = i * 4D / warn;
            for (int n = 0; n < 16; n++) {
                double a = n * 0.3927 + i * 0.1;
                double r = 3.5 * (1 - progress) + 0.5;
                ctx.dust(from.clone().add(Math.cos(a) * r, Math.sin(a * 2 + i * 0.2) * 0.8, Math.sin(a) * r), ctx.color(), 1);
            }
            for (Player p : ctx.targets()) { // red over the head: seen
                ctx.dust(p.getLocation().add(0, 2.3, 0), seen(from, p) ? Kit.DANGER : Kit.SAFE, 2);
            }
            if (i % 3 == 0) {
                ctx.sound(from, "block.note_block.didgeridoo", 2, (float) (0.5 + progress));
            }
        });
        ctx.later(warn, () -> {
            ctx.sound(from, sound, 2, 1);
            ctx.sound(from, "entity.generic.explode", 1, 0.6f);
            ctx.particle("sonic_boom", from, 1, 0, 0);
            for (Player p : ctx.targets()) {
                if (seen(from, p)) {
                    ctx.beam(from, p.getLocation().add(0, 1, 0), ctx.color(), 0.5);
                    blow.hit(ctx, p, null);
                }
            }
        });
    }

    private boolean seen(Location from, Player p) {
        return p.getLocation().distance(from) <= range && Kit.open(from, p.getLocation().add(0, 1, 0));
    }
}
