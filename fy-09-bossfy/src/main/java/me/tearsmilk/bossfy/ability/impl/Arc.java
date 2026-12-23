package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** arc: lightning from the boss to the nearest player and on from one to the next. Stand apart, or out of its range. */
public final class Arc implements Ability {

    private final int warn;
    private final double range;
    private final double jump;
    private final int jumps;
    private final double grow;
    private final Blow blow;
    private final String sound;

    public Arc(Params p) {
        warn = Math.max(20, p.ticks("warn", 1.6, 30));
        range = p.number("range", 9, 2, 60);
        jump = p.number("jump", 5, 1, 40);
        jumps = p.integer("jumps", 6, 0, 50);
        grow = p.number("grow", 25, 0, 500) / 100;
        blow = new Blow(p, 9, 0);
        sound = p.string("sound", "entity.lightning_bolt.thunder");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        ctx.hold(warn);
        Location from = Kit.ground(ctx, ctx.bossAt());
        ctx.repeat(4, warn / 4, i -> {
            Area.circle(from, range).outline(0.9).forEach(l -> ctx.dust(l.add(0, 0.15, 0), ctx.color(), 1));
            ctx.particle("electric_spark", ctx.boss().middle(), 4 + i, 0.6, 0.1);
            for (Player p : ctx.targets()) { // the circle to keep away from
                Area.circle(p.getLocation(), jump / 2).outline(1.4).forEach(l -> ctx.dust(l.add(0, 0.15, 0), new int[] {200, 200, 255}, 1));
            }
            ctx.sound(from, "block.note_block.hat", 2, 0.6f + 1.2f * i * 4 / warn);
        });
        ctx.later(warn, () -> {
            List<Player> left = ctx.targets();
            Location at = ctx.boss().middle();
            double far = range;
            double damage = blow.damage;
            List<Player> chain = new ArrayList<>();
            for (int n = 0; n <= jumps; n++) {
                Player best = null;
                for (Player p : left) {
                    double d = Kit.distance(p.getLocation(), at);
                    if (d <= far && (best == null || d < Kit.distance(best.getLocation(), at))) {
                        best = p;
                    }
                }
                if (best == null) {
                    break;
                }
                Location to = best.getLocation().add(0, 1, 0);
                bolt(ctx, at, to);
                left.remove(best);
                chain.add(best);
                at = to;
                far = jump;
            }
            if (!chain.isEmpty()) {
                ctx.sound(from, sound, 1, 1.5f);
            }
            for (Player p : chain) { // the more, the worse for all of them
                blow.hit(ctx, p, null, damage * (1 + grow * (chain.size() - 1)));
            }
        });
    }

    private void bolt(AbilityContext ctx, Location a, Location b) {
        Location at = a.clone();
        for (int i = 1; i <= 5; i++) {
            Location next = a.clone().add(b.toVector().subtract(a.toVector()).multiply(i / 5D));
            if (i < 5) {
                next.add(ctx.random().nextDouble() - 0.5, ctx.random().nextDouble() - 0.5, ctx.random().nextDouble() - 0.5);
            }
            ctx.beam(at, next, new int[] {220, 235, 255}, 0.25);
            at = next;
        }
    }
}
