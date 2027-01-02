package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/** bond: two players are tied for a time. near: stand together when it ends; far: stand apart. Alone, the boss is the other end. */
public final class Bond implements Ability {

    private final boolean near;
    private final int time;
    private final double distance;
    private final int pairs;
    private final Blow blow;
    private final String title;

    public Bond(Params p) {
        near = p.choice("mode", "far", "near", "far").equals("near");
        time = Math.max(30, p.ticks("time", 5, 60));
        distance = p.number("distance", near ? 4 : 10, 1, 60);
        pairs = p.integer("pairs", 3, 1, 50);
        blow = new Blow(p, 13, 0.4);
        title = p.text("title", "");
    }

    @Override
    public void cast(AbilityContext ctx) {
        List<Player> all = Kit.shuffled(ctx);
        ctx.busy(20);
        for (int i = 0; i < pairs && i * 2 < all.size(); i++) {
            tie(ctx, all.get(i * 2), i * 2 + 1 < all.size() ? all.get(i * 2 + 1) : null);
        }
    }

    private void tie(AbilityContext ctx, Player a, Player b) {
        Kit.title(ctx, a, title, 30);
        if (b != null) {
            Kit.title(ctx, b, title, 30);
        }
        ctx.sound(a.getLocation(), "entity.evoker.cast_spell", 1.5f, 1.2f);
        ctx.repeat(4, time / 4, i -> {
            Location to = end(ctx, b);
            if (ctx.fight().canTarget(a) && to != null) {
                ctx.beam(a.getLocation().add(0, 1, 0), to.clone().add(0, 1, 0), good(a, to) ? Kit.SAFE : Kit.DANGER, 0.8);
                if (i % 5 == 0) {
                    ctx.sound(a.getLocation(), "block.note_block.hat", 1, 0.7f + 1.1f * i * 4 / time);
                }
            }
        });
        ctx.later(time, () -> {
            Location to = end(ctx, b);
            if (!ctx.fight().canTarget(a) || to == null) {
                return;
            }
            if (good(a, to)) {
                ctx.sound(a.getLocation(), "entity.experience_orb.pickup", 1, 1.2f);
                return;
            }
            ctx.sound(a.getLocation(), "entity.lightning_bolt.impact", 1.5f, 1);
            blow.hit(ctx, a, null);
            if (b != null) {
                blow.hit(ctx, b, null);
            }
        });
    }

    private static Location end(AbilityContext ctx, Player b) {
        return b == null ? ctx.bossAt() : ctx.fight().canTarget(b) ? b.getLocation() : null;
    }

    private boolean good(Player a, Location to) {
        return Kit.distance(a.getLocation(), to) <= distance == near;
    }
}
