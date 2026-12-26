package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.mode.ActionSpec;
import me.tearsmilk.bowfy.util.Colors;
import me.tearsmilk.bowfy.util.Compat;
import me.tearsmilk.bowfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** An area that works for some seconds: a black hole, a burning floor, a healing field. */
final class Zone implements ShotManager.Live {

    private static final int STEP = 2;

    private final BowFyPlugin plugin;
    private final Context base;
    private final double radius;
    private final double pull;
    private final int every;
    private final int life;
    private final List<ActionSpec> actions;
    private final Particle particle;
    private final int[] rgb;
    private final Set<UUID> allowed = new HashSet<>();
    private final Set<UUID> refused = new HashSet<>();
    private int age;
    private boolean over;

    Zone(Context base, Params p, List<ActionSpec> actions) {
        this.plugin = base.plugin;
        this.base = base;
        this.radius = p.radius(4);
        this.pull = p.num("pull", 0D, -2D, 2D);
        this.every = Math.max(STEP, p.ticks("every", 1D));
        this.life = Math.min(1200, p.ticks("seconds", 3D));
        this.actions = actions;
        this.particle = Compat.particle(p.str("particle", "dust"));
        this.rgb = p.has("color") ? Colors.rgb(p.str("color", "")) : base.root.rgb;
    }

    void start() {
        if (plugin.shots().add(this)) {
            tick();
        }
    }

    @Override
    public Player owner() {
        return base.shooter;
    }

    @Override
    public void dispose() {
        over = true;
    }

    private void tick() {
        if (over || age > life || !base.alive() || !plugin.sched().ownsAround(base.at, radius)) {
            plugin.shots().remove(this);
            return;
        }
        try {
            circle();
            if (pull != 0) {
                pull();
            }
            if (age % every < STEP) {
                Context c = base.copy(base.at, base.dir);
                c.target = null;
                plugin.effects().run(actions, c);
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Area of mode " + base.root.id + " stopped by an error", e);
            plugin.shots().remove(this);
            return;
        }
        age += STEP;
        plugin.sched().regionLater(base.at, this::tick, STEP);
    }

    private void pull() {
        if (age % 20 < STEP) { // a second later the target may be inside a protected region
            allowed.clear();
            refused.clear();
        }
        for (LivingEntity e : base.enemies(radius)) {
            UUID id = e.getUniqueId();
            if (refused.contains(id)) {
                continue;
            }
            if (!allowed.contains(id)) { // ask the region plugins
                if (!base.hurt(e, 0.01D)) {
                    refused.add(id);
                    continue;
                }
                allowed.add(id);
            }
            Vector v = base.at.toVector().subtract(Combat.middle(e).toVector());
            double distance = v.length();
            if (distance > 0.6D) {
                e.setVelocity(e.getVelocity().multiply(0.4D).add(v.normalize().multiply(pull * Math.min(1D, distance / 3D))));
            } else {
                e.setVelocity(new Vector(0, 0.04, 0));
            }
            e.setFallDistance(0f);
        }
    }

    private void circle() {
        double turn = age * 0.25D;
        int dots = (int) Math.max(6, radius * 4);
        for (int i = 0; i < dots; i++) {
            double a = turn + Math.PI * 2 * i / dots;
            double r = pull > 0 ? radius * ((i * 7 + (life * 2 - age) / 2) % 10 + 1) / 10D : radius;
            Location l = base.at.clone().add(Math.cos(a) * r, 0.15D, Math.sin(a) * r);
            Compat.spawn(l.getWorld(), particle, l, 1, 0.02, 0, rgb);
        }
    }
}
