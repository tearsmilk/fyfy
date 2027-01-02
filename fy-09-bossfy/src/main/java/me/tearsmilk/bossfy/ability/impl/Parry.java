package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** parry: the boss waits for a hit. Who strikes gets the answer from behind; if all hold back, the boss is open. */
public final class Parry implements Ability {

    private final int warn;
    private final int time;
    private final int answer;
    private final int stun;
    private final double exposed;
    private final boolean melee;
    private final Mark mark;
    private final Blow blow;

    public Parry(Params p) {
        warn = Math.max(8, p.ticks("warn", 0.7, 30));
        time = Math.max(10, p.ticks("time", 2.5, 30));
        answer = Math.max(8, p.ticks("answer", 0.6, 10));
        stun = p.ticks("stun", 2.5, 60);
        exposed = p.number("exposed", 1.8, 1, 10);
        melee = p.flag("melee-only", false);
        mark = new Mark(p, "cone", 4.5, 120);
        blow = new Blow(p, 13, 0.7);
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + time);
        ctx.hold(warn + time);
        boolean[] over = {false};
        ctx.sound(ctx.bossAt(), "item.trident.return", 2, 0.7f);
        ctx.repeat(3, (warn + time) / 3, i -> {
            if (!over[0]) {
                boolean up = i * 3 >= warn;
                Location m = ctx.boss().middle();
                double r = ctx.boss().halfWidth() + 0.7;
                for (int s = -1; s <= 1; s++) { // crossed blades
                    ctx.dust(m.clone().add(Math.cos(i * 0.3) * r * s, s * 0.6, Math.sin(i * 0.3) * r * s), up ? Kit.DANGER : new int[] {255, 214, 64}, 2);
                    ctx.dust(m.clone().add(-Math.cos(i * 0.3) * r * s, s * 0.6, -Math.sin(i * 0.3) * r * s), up ? Kit.DANGER : new int[] {255, 214, 64}, 2);
                }
            }
        });
        ctx.later(warn, () -> ctx.filter(hit -> {
            if (!over[0] && (hit.melee || !melee)) {
                over[0] = true;
                hit.damage = 0;
                Player p = hit.player;
                ctx.later(1, () -> riposte(ctx, p));
            }
        }));
        ctx.later(warn + time, () -> {
            if (!over[0]) {
                over[0] = true;
                Kit.expose(ctx, stun, exposed);
            }
        });
    }

    private void riposte(AbilityContext ctx, Player p) {
        if (!ctx.fight().canTarget(p)) {
            return;
        }
        ctx.sound(ctx.bossAt(), "item.shield.block", 2, 1.5f);
        Location to = Blink.spot(ctx, p, 2);
        Blink.smoke(ctx, ctx.bossAt());
        ctx.boss().teleport(to);
        ctx.hold(answer + 5);
        ctx.boss().face(p.getLocation());
        Area area = mark.at(to, Kit.flat(to, p.getLocation()));
        ctx.warn(area, answer, () -> {
            Kit.burst(ctx, area, "sweep_attack", "entity.player.attack.crit");
            blow.hit(ctx, area);
        });
    }
}
