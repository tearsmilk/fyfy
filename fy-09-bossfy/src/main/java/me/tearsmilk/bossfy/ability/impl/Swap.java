package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** swap: the boss and the target change places, and where the boss stood a blast follows at once. Run. */
public final class Swap implements Ability {

    private final int warn;
    private final int fuse;
    private final double radius;
    private final Blow blow;
    private final String sound;

    public Swap(Params p) {
        warn = Math.max(10, p.ticks("warn", 1, 30));
        fuse = Math.max(12, p.ticks("fuse", 1, 30));
        radius = p.number("radius", 4, 1, 20);
        blow = new Blow(p, 13, 0.8);
        sound = p.string("sound", "item.chorus_fruit.teleport");
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player p = ctx.target();
        if (p == null) {
            return;
        }
        ctx.busy(warn + fuse);
        ctx.hold(warn + fuse);
        ctx.repeat(4, warn / 4, i -> {
            if (ctx.fight().canTarget(p)) {
                ctx.beam(ctx.boss().middle(), p.getLocation().add(0, 1, 0), ctx.color(), 0.7);
                ctx.sound(p.getLocation(), "block.note_block.pling", 1.5f, 0.6f + i * 0.15f);
            }
        });
        ctx.later(warn, () -> {
            if (!ctx.fight().canTarget(p)) {
                return;
            }
            Location mine = Kit.ground(ctx, ctx.bossAt());
            Location his = Kit.ground(ctx, p.getLocation());
            ctx.teleport(p, mine);
            ctx.boss().teleport(his);
            ctx.sound(mine, sound, 2, 0.7f);
            ctx.particle("portal", mine.clone().add(0, 1, 0), 40, 0.6, 0.4);
            Area area = Area.circle(mine, radius);
            ctx.warn(area, fuse, () -> {
                Kit.burst(ctx, area, "explosion", "entity.generic.explode");
                blow.hit(ctx, area);
            });
        });
    }
}
