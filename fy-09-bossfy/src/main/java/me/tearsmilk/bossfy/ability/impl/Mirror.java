package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** mirror: for a time hits come back to whoever dealt them. It may be only a mirror for blades or only for arrows. */
public final class Mirror implements Ability {

    private final String against;
    private final int warn;
    private final int time;
    private final double share;
    private final double cap;
    private final double taken;
    private final String sound;

    public Mirror(Params p) {
        against = p.choice("against", "all", "all", "melee", "ranged");
        warn = Math.max(10, p.ticks("warn", 1, 30));
        time = Math.max(10, p.ticks("time", 4, 60));
        share = p.number("share", 60, 0, 1000) / 100;
        cap = p.number("max", 12, 0, 10000);
        taken = p.number("taken", 20, 0, 100) / 100;
        sound = p.string("sound", "block.note_block.chime");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + 10);
        ctx.sound(ctx.bossAt(), "block.beacon.activate", 1.5f, 1.6f);
        ctx.repeat(4, (warn + time) / 4, i -> {
            boolean up = i * 4 >= warn;
            double r = ctx.boss().halfWidth() + (up ? 0.7 : 2.2 - 1.5 * i * 4 / warn);
            for (int n = 0; n < (up ? 14 : 8); n++) {
                double a = Math.PI * 2 * n / (up ? 14 : 8) + i * 0.2;
                Location l = ctx.bossAt().add(Math.cos(a) * r, 0.3 + (n + i) % 7 * 0.35, Math.sin(a) * r);
                ctx.dust(l, up ? new int[] {235, 245, 255} : ctx.color(), 1);
            }
        });
        ctx.later(warn, () -> ctx.filter(hit -> {
            if (against.equals("all") || against.equals("melee") == hit.melee) {
                double back = Math.min(cap, hit.damage * share);
                hit.damage *= taken;
                Player p = hit.player;
                ctx.later(1, () -> { // not inside the event of his own hit
                    ctx.sound(ctx.bossAt(), sound, 1.5f, 1.2f);
                    ctx.beam(ctx.boss().middle(), p.getLocation().add(0, 1, 0), new int[] {235, 245, 255}, 0.4);
                    ctx.damage(p, back);
                });
            }
        }));
        ctx.later(warn + time, () -> {});
    }
}
