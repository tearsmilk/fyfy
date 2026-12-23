package me.tearsmilk.bossfy.boss.look;

import me.tearsmilk.bossfy.boss.Appearance;
import me.tearsmilk.bossfy.boss.BossBody;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

/** aura: particles around the body. Shapes: cloud, ring, helix, wings, steps. */
public final class Aura implements Appearance {

    private final String shape;
    private final Particle particle;
    private final int[] color;
    private final int count;
    private final int every;
    private final double radius;

    private Aura(Params p) {
        shape = p.choice("shape", "cloud", "cloud", "ring", "helix", "wings", "steps");
        String name = p.string("particle", "dust");
        Particle found = Compat.particle(name);
        particle = found == null ? Compat.particle("dust") : found;
        color = p.color("color", "#FFFFFF");
        count = p.integer("count", 4, 1, 60);
        every = Math.max(1, p.ticks("every", 0.2, 10));
        radius = p.number("radius", 0.8, 0.1, 6);
    }

    public static Factory reader(Params p) {
        Aura a = new Aura(p); // has no state of a fight, one object is enough
        return () -> a;
    }

    @Override
    public void attach(BossBody body, LivingEntity entity) {}

    @Override
    public void tick(BossBody body, LivingEntity entity, long tick) {
        if (tick % every != 0 || Parts.hidden(entity)) {
            return;
        }
        Location at = entity.getLocation();
        double h = entity.getHeight();
        double r = entity.getWidth() / 2 + radius;
        switch (shape) {
            case "ring":
                for (int i = 0; i < count; i++) {
                    double a = tick * 0.05 + Math.PI * 2 * i / count;
                    dot(at.clone().add(Math.cos(a) * r, h * 0.5, Math.sin(a) * r));
                }
                break;
            case "helix":
                for (int i = 0; i < count; i++) {
                    double a = tick * 0.15 + Math.PI * 2 * i / count;
                    dot(at.clone().add(Math.cos(a) * r, h * ((tick % 40) / 40D), Math.sin(a) * r));
                }
                break;
            case "wings": {
                Vector back = at.getDirection().setY(0);
                back = back.lengthSquared() < 1e-6 ? new Vector(0, 0, -1) : back.normalize().multiply(-1);
                Vector side = new Vector(-back.getZ(), 0, back.getX());
                double flap = 0.75 + 0.2 * Math.sin(tick * 0.12);
                for (int i = 1; i <= count; i++) {
                    double t = (double) i / count;
                    double up = h * 0.7 + Math.sin(t * Math.PI) * radius * 0.8 - t * radius * 0.3;
                    for (int s = -1; s <= 1; s += 2) {
                        dot(at.clone().add(back.clone().multiply(entity.getWidth() / 2 + 0.2 + t * 0.4)).add(side.clone().multiply(s * t * radius * flap)).add(0, up, 0));
                    }
                }
                break;
            }
            case "steps":
                Compat.spawn(at.getWorld(), particle, at.add(0, 0.1, 0), count, r * 0.4, 0.01, color);
                break;
            default:
                Compat.spawn(at.getWorld(), particle, at.add(0, h * 0.5, 0), count, r * 0.6, 0.01, color);
        }
    }

    private void dot(Location l) {
        Compat.spawn(l.getWorld(), particle, l, 1, 0, 0, color);
    }

    @Override
    public void remove() {}
}
