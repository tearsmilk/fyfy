package me.tearsmilk.bossfy.boss.look;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.boss.Appearance;
import me.tearsmilk.bossfy.boss.BossBody;
import me.tearsmilk.bossfy.fight.Entities;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Blocks and items that belong to the body. orbit: they circle around it; fixed: they sit at a place counted from
 * the feet and turn with the body (a crown, spikes on the back, a shield before the chest).
 */
public final class Parts implements Appearance {

    /** One line of "looks:". */
    private static final class Setup {
        final Part.Skin skin;
        final boolean orbit;
        final int count;
        final double radius;
        final double height;
        final double turn;
        final double bob;
        final double tilt;
        final double[] at = new double[3];
        final double spin;
        final float yaw;
        final float pitch;

        Setup(Params p, boolean orbit) {
            this.orbit = orbit;
            skin = Part.Skin.read(p, "", "", 0.6);
            if (skin == null && !p.has("block") && !p.has("item")) {
                p.problem("write what to show: 'block' or 'item'");
            }
            count = orbit ? p.integer("count", 3, 1, 16) : 1;
            radius = orbit ? p.number("radius", 1.2, 0, 10) : 0;
            height = orbit ? p.number("height", 0.6, -1, 5) : 0;
            turn = orbit ? p.number("speed", 90, -1080, 1080) : 0;
            tilt = orbit ? p.number("tilt", 0, 0, 90) : 0;
            at[0] = orbit ? 0 : p.number("right", 0, -8, 8);
            at[1] = orbit ? 0 : p.number("up", 1, -2, 12);
            at[2] = orbit ? 0 : p.number("forward", 0, -8, 8);
            bob = p.number("bob", 0, 0, 3);
            spin = p.number("spin", 0, -1080, 1080);
            yaw = (float) p.number("yaw", 0, -180, 180);
            pitch = (float) p.number("pitch", 0, -90, 90);
        }
    }

    private static final int EVERY = 2;

    private final BossFyPlugin plugin;
    private final Setup setup;
    private final List<Part> parts = new ArrayList<>();

    private Parts(BossFyPlugin plugin, Setup setup) {
        this.plugin = plugin;
        this.setup = setup;
    }

    public static Factory orbit(BossFyPlugin plugin, Params p) {
        Setup s = new Setup(p, true);
        return s.skin == null ? null : () -> new Parts(plugin, s);
    }

    public static Factory fixed(BossFyPlugin plugin, Params p) {
        Setup s = new Setup(p, false);
        return s.skin == null ? null : () -> new Parts(plugin, s);
    }

    /** The boss is under the ground or unseen for a moment. */
    static boolean hidden(LivingEntity e) {
        return Veil.hides(e);
    }

    @Override
    public void attach(BossBody body, LivingEntity entity) {
        remove();
        String fight = plugin.entities().fight(entity);
        for (int i = 0; i < setup.count; i++) {
            Location at = place(entity, 0, i);
            Part part = Part.make(setup.skin, at, type -> {
                Entity e = plugin.entities().spawn(at, type, fight, Entities.Role.PART);
                e.setInvulnerable(true);
                return e;
            });
            if (part != null) {
                parts.add(part);
            }
        }
    }

    @Override
    public void tick(BossBody body, LivingEntity entity, long tick) {
        if (tick % EVERY == 0) {
            for (int i = 0; i < parts.size(); i++) {
                Location l = place(entity, tick, i);
                parts.get(i).move(hidden(entity) ? l.subtract(0, entity.getHeight() + 4, 0) : l);
            }
        }
    }

    private Location place(LivingEntity e, long tick, int i) {
        Location l = e.getLocation();
        double wave = Math.sin(tick * 0.12 + i) * setup.bob;
        if (setup.orbit) {
            double a = Math.toRadians(setup.turn) * tick / 20 + Math.PI * 2 * i / Math.max(1, setup.count);
            double r = e.getWidth() / 2 + setup.radius;
            double up = Math.sin(a) * Math.sin(Math.toRadians(setup.tilt)) * r;
            l.add(Math.cos(a) * r, e.getHeight() * setup.height + up + wave, Math.sin(a) * r);
            l.setYaw((float) Math.toDegrees(a) + setup.yaw + spin(tick));
        } else {
            double a = Math.toRadians(l.getYaw());
            double sin = Math.sin(a);
            double cos = Math.cos(a);
            l.add(-sin * setup.at[2] - cos * setup.at[0], setup.at[1] + wave, cos * setup.at[2] - sin * setup.at[0]);
            l.setYaw(l.getYaw() + setup.yaw + spin(tick));
        }
        l.setPitch(setup.pitch);
        return l;
    }

    private float spin(long tick) {
        return (float) (setup.spin * tick / 20 % 360);
    }

    @Override
    public void remove() {
        parts.forEach(Part::remove);
        parts.clear();
    }
}
