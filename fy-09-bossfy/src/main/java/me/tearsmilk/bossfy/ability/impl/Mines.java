package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.boss.look.Part;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** mines: they lie around for a time and go off a moment after somebody steps on one, or when a neighbour goes off. */
public final class Mines implements Ability {

    private static final class Mine {
        Location at;
        Part part;
        boolean lit;
    }

    private final int count;
    private final int arm;
    private final int time;
    private final int fuse;
    private final double spread;
    private final double trigger;
    private final double radius;
    private final boolean chain;
    private final Blow blow;
    private final Part.Skin skin;

    public Mines(Params p) {
        count = p.integer("count", 8, 1, 40);
        arm = Math.max(10, p.ticks("arm", 1.5, 30));
        time = Math.max(20, p.ticks("time", 15, 300));
        fuse = Math.max(4, p.ticks("fuse", 0.4, 10));
        spread = p.number("spread", 14, 2, 60);
        trigger = p.number("trigger", 1.2, 0.4, 8);
        radius = p.number("radius", 2.5, 0.5, 12);
        chain = p.flag("chain", false);
        blow = new Blow(p, 10, 0.9);
        skin = Part.Skin.read(p, "TNT", "", 0.5);
    }

    @Override
    public void cast(AbilityContext ctx) {
        List<Mine> mines = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Location at = ctx.place(ctx.bossAt(), 2, spread);
            if (at == null || ctx.nearest(at) != null && Kit.near(ctx.nearest(at), at, trigger + 0.8)) {
                continue; // never under somebody's feet
            }
            Mine m = new Mine();
            m.at = at;
            m.part = Kit.part(ctx, skin, at.clone().add(0, 0.2, 0));
            mines.add(m);
        }
        ctx.sound(ctx.bossAt(), "entity.item.pickup", 1.5f, 0.5f);
        ctx.repeat(2, (arm + time) / 2, i -> {
            boolean ready = i * 2 >= arm;
            for (Mine m : new ArrayList<>(mines)) {
                if (i % 6 == 0) {
                    Area.circle(m.at.clone().add(0, 0.15, 0), trigger).outline(0.9).forEach(l -> ctx.dust(l, ready ? Kit.DANGER : new int[] {200, 200, 200}, 1));
                }
                Player p = ready && !m.lit ? ctx.nearest(m.at) : null;
                if (p != null && Kit.near(p, m.at, trigger)) {
                    light(ctx, mines, m);
                }
            }
        });
        ctx.later(arm + time + 1, () -> mines.forEach(m -> {
            if (m.part != null) {
                m.part.remove();
            }
        }));
    }

    private void light(AbilityContext ctx, List<Mine> mines, Mine m) {
        m.lit = true;
        Area area = Area.circle(m.at, radius);
        ctx.sound(m.at, "entity.tnt.primed", 1.5f, 1.4f);
        ctx.warn(area, fuse, () -> {
            mines.remove(m);
            if (m.part != null) {
                m.part.remove();
            }
            Kit.burst(ctx, area, "explosion", "entity.generic.explode");
            blow.hit(ctx, area);
            if (chain) {
                for (Mine o : new ArrayList<>(mines)) {
                    if (!o.lit && Kit.distance(o.at, m.at) <= radius + 1.5) {
                        light(ctx, mines, o);
                    }
                }
            }
        });
    }
}
