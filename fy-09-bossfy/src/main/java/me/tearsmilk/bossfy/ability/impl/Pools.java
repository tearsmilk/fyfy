package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** pools: harmful puddles that stay for a time. Lead them to the edge of the arena, or there will be no place left. */
public final class Pools implements Ability {

    private final int count;
    private final int warn;
    private final int time;
    private final int every;
    private final double radius;
    private final boolean players;
    private final double spread;
    private final Material block;
    private final Blow blow;
    private final String sound;

    public Pools(Params p) {
        count = p.integer("count", 3, 1, 30);
        warn = Math.max(15, p.ticks("warn", 1.3, 30));
        time = Math.max(20, p.ticks("time", 10, 120));
        every = Math.max(5, p.ticks("every", 0.7, 10));
        radius = p.number("radius", 2.5, 0.5, 15);
        players = p.choice("at", "players", "players", "arena").equals("players");
        spread = p.number("spread", 14, 2, 60);
        block = p.has("block") ? p.material("block", null) : null;
        blow = new Blow(p, 4, 0);
        sound = p.string("sound", "block.slime_block.place");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        Puddles all = new Puddles(ctx, blow, every, block);
        List<Player> who = Kit.shuffled(ctx);
        for (int i = 0; i < count; i++) {
            Location at = players && i < who.size() ? ctx.floor(who.get(i).getLocation())
                    : ctx.place(players ? ctx.bossAt() : Kit.middle(ctx), 0, spread);
            if (at != null) {
                ctx.warn(Area.circle(at, radius), warn, () -> {
                    ctx.sound(at, sound, 1.5f, 0.7f);
                    all.add(at, radius, time);
                });
            }
        }
        ctx.repeat(2, (warn + time) / 2 + 2, all::tick);
    }
}
