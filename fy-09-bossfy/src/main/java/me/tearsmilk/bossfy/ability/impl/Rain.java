package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.boss.look.Part;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** rain: many small marks one after another, something falls on each. Keep moving, between the marks. */
public final class Rain implements Ability {

    private final int count;
    private final int every;
    private final int warn;
    private final double radius;
    private final double spread;
    private final boolean players;
    private final Blow blow;
    private final Part.Skin skin;
    private final String sound;
    private final String particle;

    public Rain(Params p) {
        count = p.integer("count", 12, 1, 200);
        every = Math.max(1, p.ticks("every", 0.25, 10));
        warn = Math.max(10, p.ticks("warn", 1.1, 30));
        radius = p.number("radius", 2, 0.5, 12);
        spread = p.number("spread", 5, 0, 40);
        players = p.choice("at", "players", "players", "arena").equals("players");
        blow = new Blow(p, 8, 0.5);
        skin = Part.Skin.read(p, "", "", 1);
        sound = p.string("sound", "entity.generic.explode");
        particle = p.string("particle", "explosion");
    }

    @Override
    public void cast(AbilityContext ctx) {
        ctx.busy(20);
        ctx.repeat(every, count, i -> {
            Player p = players ? ctx.targets().stream().skip(ctx.random().nextInt(Math.max(1, ctx.targets().size()))).findFirst().orElse(null) : null;
            Location at;
            if (p != null) {
                double a = ctx.random().nextDouble() * Math.PI * 2;
                double r = i % 3 == 0 ? 0 : spread * Math.sqrt(ctx.random().nextDouble()); // every third one is aimed
                at = ctx.floor(ctx.clamp(p.getLocation().add(Math.cos(a) * r, 0.5, Math.sin(a) * r), 0.5));
            } else {
                at = ctx.place(Kit.middle(ctx), 0, Math.max(spread, 3));
            }
            if (at != null) {
                drop(ctx, at);
            }
        });
    }

    private void drop(AbilityContext ctx, Location at) {
        double top = Math.min(9, ctx.arena().box.maxY - at.getY());
        Part part = Kit.part(ctx, skin, at.clone().add(0, top, 0));
        if (part != null) {
            ctx.repeat(2, warn / 2, i -> part.move(at.clone().add(0, top * Math.max(0, 1 - 2D * (i + 1) / warn) + 0.3, 0)));
        }
        Area area = Area.circle(at, radius);
        ctx.warn(area, warn, () -> {
            if (part != null) {
                part.remove();
            }
            Kit.burst(ctx, area, particle, sound);
            blow.hit(ctx, area);
        });
    }
}
