package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** hush: mode still: do not move while it lasts; mode dance: do not stand. A title and a sound tell when it begins. */
public final class Hush implements Ability {

    private final boolean still;
    private final int warn;
    private final int time;
    private final int every;
    private final Blow blow;
    private final String title;
    private final String sound;

    public Hush(Params p) {
        still = p.choice("mode", "still", "still", "dance").equals("still");
        warn = Math.max(20, p.ticks("warn", 1.6, 30));
        time = Math.max(10, p.ticks("time", 2.5, 30));
        every = Math.max(8, p.ticks("every", 0.6, 10));
        blow = new Blow(p, 7, 0);
        title = p.text("title", "");
        sound = p.string("sound", "entity.elder_guardian.curse");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(warn + time);
        ctx.hold(warn + time);
        for (Player p : ctx.targets()) {
            Kit.title(ctx, p, title, warn + time);
        }
        Map<UUID, Location> was = new HashMap<>();
        Map<UUID, Integer> bad = new HashMap<>();
        Map<UUID, Long> last = new HashMap<>();
        ctx.repeat(5, warn / 5, i -> {
            ctx.sound(ctx.bossAt(), "block.note_block.chime", 2, 0.6f + 1.2f * i * 5 / warn);
            feet(ctx, new int[] {255, 214, 64});
        });
        ctx.later(warn, () -> {
            ctx.sound(ctx.bossAt(), sound, 1, 1.4f);
            ctx.targets().forEach(p -> was.put(p.getUniqueId(), p.getLocation()));
            ctx.repeat(2, time / 2, i -> {
                if (i % 2 == 0) {
                    feet(ctx, still ? Kit.DANGER : ctx.color());
                }
                for (Player p : ctx.targets()) {
                    Location now = p.getLocation();
                    Location old = was.put(p.getUniqueId(), now);
                    boolean moved = old != null && old.getWorld().equals(now.getWorld()) && Kit.distance(old, now) > 0.08;
                    // a slip of a moment is forgiven: two samples to be caught moving, five to be caught standing
                    int n = old == null || moved != still ? 0 : bad.getOrDefault(p.getUniqueId(), 0) + 1;
                    bad.put(p.getUniqueId(), n);
                    if (n >= (still ? 2 : 5) && ctx.tick() - last.getOrDefault(p.getUniqueId(), -1000L) >= every) {
                        last.put(p.getUniqueId(), ctx.tick());
                        ctx.sound(now, "entity.lightning_bolt.impact", 1, 1.5f);
                        blow.hit(ctx, p, null);
                    }
                }
            });
        });
    }

    private void feet(AbilityContext ctx, int[] rgb) {
        for (Player p : ctx.targets()) {
            for (int a = 0; a < 6; a++) {
                ctx.dust(p.getLocation().add(Math.cos(a * 1.047) * 0.7, 0.15, Math.sin(a * 1.047) * 0.7), rgb, 1);
            }
        }
    }
}
