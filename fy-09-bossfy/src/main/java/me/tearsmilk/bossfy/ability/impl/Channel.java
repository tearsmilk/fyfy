package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** channel: the boss gathers power. Deal enough damage together before it is ready, or everybody is hit. */
public final class Channel implements Ability {

    private final int time;
    private final double need;
    private final int stun;
    private final double exposed;
    private final double heal;
    private final Blow blow;
    private final String title;
    private final String sound;

    public Channel(Params p) {
        time = Math.max(40, p.ticks("time", 8, 60));
        need = p.number("need", 6, 0.1, 90) / 100;
        stun = p.ticks("stun", 4, 60);
        exposed = p.number("exposed", 1.5, 1, 10);
        heal = p.number("heal", 0, 0, 100) / 100;
        blow = new Blow(p, 20, 0.6);
        title = p.text("title", "");
        sound = p.string("sound", "entity.generic.explode");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(time);
        ctx.hold(time);
        ctx.targets().forEach(p -> Kit.title(ctx, p, title, 40));
        double[] dealt = {0};
        double want = ctx.fight().ledger.max() * need;
        boolean[] over = {false};
        double[] before = {ctx.fight().ledger.health()};
        ctx.sound(ctx.bossAt(), "block.beacon.activate", 2, 0.5f);
        ctx.repeat(4, time / 4, i -> {
            if (over[0]) {
                return;
            }
            double now = ctx.fight().ledger.health();
            dealt[0] += Math.max(0, before[0] - now);
            before[0] = now;
            if (dealt[0] >= want) {
                over[0] = true;
                ctx.sound(ctx.bossAt(), "block.glass.break", 2, 0.6f);
                Kit.expose(ctx, stun, exposed);
                return;
            }
            double progress = i * 4D / time;
            double broken = dealt[0] / want;
            for (int n = 0; n < 24; n++) { // red: how near it is; green: how much is already done against it
                double a = Math.PI * 2 * n / 24;
                if (n < 24 * progress) {
                    ctx.dust(ctx.bossAt().add(Math.cos(a) * 2.4, 0.3, Math.sin(a) * 2.4), Kit.DANGER, 1);
                }
                if (n < 24 * broken) {
                    ctx.dust(ctx.bossAt().add(Math.cos(a) * 1.9, 0.6, Math.sin(a) * 1.9), Kit.SAFE, 1);
                }
            }
            if (i % 3 == 0) {
                ctx.sound(ctx.bossAt(), "block.note_block.didgeridoo", 2, (float) (0.5 + 1.4 * progress));
            }
        });
        ctx.later(time, () -> {
            if (over[0]) {
                return;
            }
            over[0] = true;
            Location at = ctx.boss().middle();
            ctx.particle("explosion_emitter", at, 2, 1, 0);
            ctx.sound(at, sound, 2, 0.5f);
            for (Player p : ctx.targets()) {
                blow.hit(ctx, p, ctx.bossAt());
            }
            ctx.heal(ctx.fight().ledger.max() * heal);
        });
    }
}
