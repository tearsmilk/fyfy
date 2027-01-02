package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** gaze: at the last signal nobody may look at the boss. Turn away. */
public final class Gaze implements Ability {

    private final int warn;
    private final double cos;
    private final double range;
    private final Blow blow;
    private final String title;
    private final String sound;

    public Gaze(Params p) {
        warn = Math.max(25, p.ticks("warn", 2.5, 30));
        cos = Math.cos(Math.toRadians(p.number("angle", 130, 20, 300) / 2));
        range = p.number("range", 40, 3, 100);
        blow = new Blow(p, 12, 0);
        title = p.text("title", "");
        sound = p.string("sound", "entity.enderman.scream");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn);
        ctx.hold(warn + 5);
        ctx.targets().forEach(p -> Kit.title(ctx, p, title, warn));
        ctx.repeat(5, warn / 5, i -> {
            Location eye = ctx.boss().middle().add(0, 0.6, 0);
            double r = 0.4 + 1.6 * i * 5 / warn;
            for (int a = 0; a < 16; a++) {
                ctx.dust(eye.clone().add(Math.cos(a * 0.3927) * r, Math.sin(a * 0.3927) * r * 0.5, 0), ctx.color(), 1);
                ctx.dust(eye.clone().add(0, Math.sin(a * 0.3927) * r * 0.5, Math.cos(a * 0.3927) * r), ctx.color(), 1);
            }
            ctx.sound(eye, "block.note_block.bell", 2, 0.6f + 1.3f * i * 5 / warn);
        });
        ctx.later(warn, () -> {
            Location eye = ctx.boss().middle();
            ctx.sound(eye, sound, 2, 0.7f);
            ctx.particle("flash", eye, 1, 0, 0);
            for (Player p : ctx.targets()) {
                Vector look = Kit.flat(p.getLocation().getDirection());
                if (p.getLocation().distance(eye) <= range && look.dot(Kit.flat(p.getLocation(), eye)) > cos && Kit.open(p.getEyeLocation(), eye)) {
                    blow.hit(ctx, p, null);
                }
            }
        });
    }
}
