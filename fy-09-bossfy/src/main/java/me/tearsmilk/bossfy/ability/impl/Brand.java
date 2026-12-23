package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * brand: some players carry a charge that goes off around them. Take it away from the others. If the boss stands
 * in the blast it is dazed, so a brave one brings it back.
 */
public final class Brand implements Ability {

    private final int count;
    private final int time;
    private final double radius;
    private final double self;
    private final int stun;
    private final double exposed;
    private final Blow blow;
    private final String title;

    public Brand(Params p) {
        count = p.integer("count", 1, 1, 50);
        time = Math.max(30, p.ticks("time", 4, 60));
        radius = p.number("radius", 4.5, 1, 20);
        self = p.number("self", 30, 0, 100) / 100;
        stun = p.ticks("stun", 2, 60);
        exposed = p.number("exposed", 1.4, 1, 10);
        blow = new Blow(p, 14, 0.9);
        title = p.text("title", "");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(20);
        List<Player> who = Kit.shuffled(ctx);
        boolean[] dazed = {false};
        for (Player p : who.subList(0, Math.min(count, who.size()))) {
            Kit.title(ctx, p, title, 30);
            ctx.sound(p.getLocation(), "entity.tnt.primed", 2, 0.8f);
            ctx.repeat(4, time / 4, i -> {
                if (ctx.fight().canTarget(p)) {
                    Location at = p.getLocation().add(0, 0.2, 0);
                    Area.circle(at, radius).outline(1).forEach(l -> ctx.dust(l, Kit.DANGER, 1));
                    ctx.dust(p.getLocation().add(0, 2.4, 0), ctx.color(), 3);
                    ctx.sound(at, "block.note_block.hat", 1, 0.6f + 1.3f * i * 4 / time);
                }
            });
            ctx.later(time, () -> {
                if (!ctx.fight().canTarget(p)) {
                    return;
                }
                Area area = Area.circle(p.getLocation(), radius);
                Kit.burst(ctx, area, "explosion", "entity.generic.explode");
                for (Player o : ctx.inside(area)) {
                    blow.hit(ctx, o, o == p ? null : area.center, o.getUniqueId().equals(p.getUniqueId()) ? blow.damage * self : blow.damage);
                }
                if (!dazed[0] && Kit.distance(ctx.bossAt(), area.center) <= radius + ctx.boss().halfWidth()) {
                    dazed[0] = true;
                    Kit.expose(ctx, stun, exposed);
                }
            });
        }
    }
}
