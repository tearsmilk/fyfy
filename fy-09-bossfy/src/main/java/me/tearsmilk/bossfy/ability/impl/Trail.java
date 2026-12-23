package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;

/** trail: where the boss walks the floor stays dangerous for a while. Lead it so that you keep a way out. */
public final class Trail implements Ability {

    private final int time;
    private final int stay;
    private final int every;
    private final double radius;
    private final double speed;
    private final Material block;
    private final Blow blow;

    public Trail(Params p) {
        time = Math.max(20, p.ticks("time", 8, 120));
        stay = Math.max(20, p.ticks("stay", 6, 120));
        every = Math.max(5, p.ticks("every", 0.7, 10));
        radius = p.number("radius", 1.4, 0.5, 6);
        speed = p.number("speed", 1.25, 0.1, 4);
        block = p.has("block") ? p.material("block", null) : null;
        blow = new Blow(p, 4, 0);
    }

    @Override
    public void cast(AbilityContext ctx) {
        Puddles all = new Puddles(ctx, blow, every, block);
        ctx.boss().speed(ctx.fight().phase().speed * speed);
        ctx.onClose(() -> ctx.boss().speed(ctx.fight().phase().speed));
        ctx.sound(ctx.bossAt(), "item.firecharge.use", 1.5f, 0.6f);
        Location[] last = {null};
        ctx.repeat(4, time / 4, i -> {
            Location at = ctx.floor(ctx.bossAt());
            if (at != null && (last[0] == null || Kit.distance(last[0], at) > radius)) {
                last[0] = at;
                ctx.later(12, () -> all.add(at, radius, stay)); // whoever fights it at arm's length has time to step out
            }
        });
        ctx.later(time, () -> ctx.boss().speed(ctx.fight().phase().speed));
        ctx.repeat(2, (time + stay) / 2, all::tick);
    }
}
