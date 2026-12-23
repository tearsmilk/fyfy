package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.ShotContext;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** One moment of one shot. Copies are cheap; a running projectile makes a new one for every trigger. */
public final class Context implements ShotContext {

    final BowFyPlugin plugin;
    final Player shooter;
    final Mode root;
    /** The projectile this moment belongs to; its on-kill list is used. */
    final Mode mode;
    final double power;
    /** Which life of the shooter this belongs to: death, quit or a reload ends everything. */
    final long ticket;
    final int depth;
    boolean killing;
    boolean flame;
    int punch;
    Location at;
    Vector dir;
    /** A sub-projectile starts inside the target of its parent and must not hit it at once. */
    LivingEntity skip;
    LivingEntity target;
    Block block;
    double dealt;

    Context(BowFyPlugin plugin, Player shooter, Mode root, Mode mode, double power, long ticket, int depth, Location at, Vector dir) {
        this.plugin = plugin;
        this.shooter = shooter;
        this.root = root;
        this.mode = mode;
        this.power = power;
        this.ticket = ticket;
        this.depth = depth;
        this.at = at.clone();
        this.dir = dir.lengthSquared() < 1e-9 ? new Vector(0, 1, 0) : dir.clone().normalize();
    }

    Context copy(Location at, Vector dir) {
        Context c = new Context(plugin, shooter, root, mode, power, ticket, depth, at, dir);
        c.killing = killing;
        c.flame = flame;
        c.punch = punch;
        c.target = target;
        c.block = block;
        c.dealt = dealt;
        return c;
    }

    /** The same shot, one level deeper, for a sub-projectile. */
    Context sub(Mode part, double factor) {
        Context c = new Context(plugin, shooter, root, part, power * factor, ticket, depth + 1, at, dir);
        c.killing = killing;
        c.skip = target;
        return c;
    }

    /** False after death, quit, world change or reload, and on Folia when the shooter is in another region. */
    boolean alive() {
        return plugin.shots().valid(shooter, ticket) && plugin.sched().owns(shooter) && !shooter.isDead()
                && shooter.getWorld().equals(at.getWorld());
    }

    @Override
    public Player shooter() {
        return shooter;
    }

    @Override
    public String mode() {
        return root.id;
    }

    @Override
    public Location location() {
        return at.clone();
    }

    @Override
    public Vector direction() {
        return dir.clone();
    }

    @Override
    public LivingEntity target() {
        return target;
    }

    @Override
    public Block block() {
        return block;
    }

    @Override
    public double power() {
        return power;
    }

    @Override
    public double dealt() {
        return dealt;
    }

    @Override
    public boolean hurt(LivingEntity victim, double damage) {
        if (victim.isDead() || victim.getHealth() <= 0D) {
            return false;
        }
        Combat.Result r = plugin.combat().hurt(shooter, victim, damage);
        if (victim.equals(target)) {
            dealt += r.dealt;
        }
        if (r.allowed && !killing && (victim.isDead() || victim.getHealth() <= 0D)) {
            Context kill = copy(victim.getLocation().add(0, victim.getHeight() / 2, 0), dir);
            kill.killing = true; // kills made by on-kill actions do not start another chain
            kill.target = null;
            plugin.effects().run(mode.actions("on-kill"), kill);
        }
        return r.allowed;
    }

    @Override
    public List<LivingEntity> enemies(double radius) {
        return plugin.combat().near(shooter, at, radius, Mode.Hits.ENEMIES);
    }

    @Override
    public List<LivingEntity> allies(double radius) {
        return plugin.combat().near(shooter, at, radius, Mode.Hits.ALLIES);
    }
}
