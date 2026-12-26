package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/** burden: one heavy blow on one circle, divided among all who stand in it. If nobody carries it, everybody pays. */
public final class Burden implements Ability {

    private final double radius;
    private final int warn;
    private final Blow blow;
    private final String title;
    private final String sound;

    public Burden(Params p) {
        radius = p.number("radius", 3.5, 1, 15);
        warn = Math.max(25, p.ticks("warn", 3, 60));
        blow = new Blow(p, 24, 0);
        title = p.text("title", "");
        sound = p.string("sound", "block.anvil.land");
    }

    @Override
    public void cast(AbilityContext ctx) {
        Player target = ctx.target();
        if (target == null) {
            return;
        }
        ctx.busy(warn);
        ctx.targets().forEach(p -> Kit.title(ctx, p, title, 30));
        Location at = Kit.ground(ctx, target.getLocation());
        Area area = Area.circle(at, radius);
        ctx.repeat(5, warn / 5, i -> { // arrows down: come here
            ctx.dust(at.clone().add(0, 4 - i % 5 * 0.7, 0), Kit.SAFE, 4);
        });
        ctx.warn(area, warn, new int[] {255, 200, 60}, () -> {
            Kit.burst(ctx, area, "explosion", sound);
            List<Player> in = ctx.inside(area);
            List<Player> hit = in.isEmpty() ? ctx.targets() : in;
            for (Player p : hit) {
                blow.hit(ctx, p, null, in.isEmpty() ? blow.damage * 0.6 : blow.damage / in.size());
            }
        });
    }
}
