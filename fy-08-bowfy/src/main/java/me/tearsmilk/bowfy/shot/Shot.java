package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.FlightModifier;
import me.tearsmilk.bowfy.api.event.BowHitEvent;
import me.tearsmilk.bowfy.mode.ActionSpec;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Compat;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * A projectile in flight. Moves once per tick on the thread that owns the place it is in,
 * looks for entities and blocks on the way and starts the action lists of its mode.
 */
final class Shot implements ShotManager.Live {

    private static final class Hit {
        final LivingEntity entity;
        final double distance;

        Hit(LivingEntity entity, double distance) {
            this.entity = entity;
            this.distance = distance;
        }
    }

    private final BowFyPlugin plugin;
    private final Context base;
    private final Mode mode;
    private final Carrier carrier;
    private final World world;
    private final Particle trail;
    private final Set<UUID> done = new HashSet<>();
    private final double directDamage;
    /** How far around itself the projectile looks for targets: all of it must belong to this thread. */
    private final double margin;

    private final Location at;
    private Vector velocity;
    private int age;
    private int pierce;
    private int pass;
    private int bounces;
    private int stuck = -1;
    private LivingEntity stuckTo;
    private boolean returning;
    private boolean over;

    /** @param damage direct damage of the projectile, already multiplied */
    Shot(Context base, Vector velocity, double damage) {
        this.plugin = base.plugin;
        this.base = base;
        this.mode = base.mode;
        this.world = base.at.getWorld();
        this.at = base.at.clone();
        this.velocity = velocity.clone();
        this.directDamage = damage;
        this.margin = Math.max(3D, mode.size + 2D);
        if (base.skip != null) {
            done.add(base.skip.getUniqueId());
        }
        this.pierce = mode.pierce;
        this.pass = mode.passBlocks;
        this.bounces = mode.bounce;
        this.carrier = new Carrier(plugin, mode.look, mode.item, mode.scale);
        this.trail = mode.trail.isEmpty() ? null : Compat.particle(mode.trail);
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
        carrier.removeNow();
    }

    private void end() {
        over = true;
        carrier.remove();
        plugin.shots().remove(this);
    }

    private void tick() {
        if (over) {
            return;
        }
        try {
            if (!base.alive() || !plugin.sched().ownsAround(at, margin)) {
                end();
                return;
            }
            step();
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Projectile of mode " + mode.id + " stopped by an error", e);
            end();
        }
        if (!over) {
            plugin.sched().regionLater(at, this::tick, 1L);
        }
    }

    private Context now() {
        return base.copy(at, velocity);
    }

    private void step() {
        if (stuck >= 0) {
            stay();
            return;
        }
        if (++age > mode.life) {
            expire();
            return;
        }
        steer();
        double length = velocity.length();
        Location to = at.clone().add(velocity);
        if (!loaded(to) || to.getY() < -128 || to.getY() > 1024 || !plugin.sched().ownsAround(to, margin)) {
            end();
            return;
        }
        if (length > 1e-4) {
            travel(length);
            if (over) {
                return;
            }
        }
        if (returning && at.distanceSquared(base.shooter.getEyeLocation()) < 2.5D) {
            Compat.sound(at, "entity.item.pickup", 0.6f, 0.8f);
            end();
            return;
        }
        if (!returning) {
            velocity.multiply(mode.drag);
            velocity.setY(velocity.getY() - mode.gravity);
            if (velocity.lengthSquared() > 36D) {
                velocity.normalize().multiply(6D);
            }
        }
        carrier.move(at, velocity);
        for (ActionSpec a : mode.actions("on-fly")) {
            if (age % a.params.integer("every", 4, 1, 1200) == 0) {
                plugin.effects().run(a, now());
            }
        }
    }

    /** Homing, coming back and flight blocks. */
    private void steer() {
        if (mode.returnAfter > 0 && age >= mode.returnAfter && !returning) {
            comeBack();
        }
        if (returning) {
            Vector home = base.shooter.getEyeLocation().toVector().subtract(at.toVector());
            double speed = Math.max(0.6D, Math.min(mode.speed, home.length()));
            velocity = home.lengthSquared() < 1e-6 ? new Vector(0, 0.01, 0) : home.normalize().multiply(speed);
            return;
        }
        if (mode.homingRadius > 0 && age > mode.homingDelay && (!mode.homingAfterBounce || bounces < mode.bounce)) {
            LivingEntity goal = goal();
            if (goal != null) {
                velocity = turn(velocity, Combat.middle(goal).toVector().subtract(at.toVector()), mode.homingTurn);
            }
        }
        for (String id : mode.flight) {
            FlightModifier f = plugin.effects().flight(id);
            if (f != null) {
                Vector v = f.apply(now(), velocity.clone(), age, mode.raw.child("projectile"));
                if (v != null && Double.isFinite(v.lengthSquared())) {
                    velocity = v.lengthSquared() > 36D ? v.normalize().multiply(6D) : v;
                }
            }
        }
    }

    /** The nearest one in front that can be seen. */
    private LivingEntity goal() {
        for (LivingEntity e : plugin.combat().near(base.shooter, at, mode.homingRadius, mode.hits)) {
            Vector to = Combat.middle(e).toVector().subtract(at.toVector());
            double distance = to.length();
            if (!done.contains(e.getUniqueId()) && distance > 0.1D && (mode.homingAfterBounce || to.dot(velocity) > 0)
                    && world.rayTraceBlocks(at, to.normalize(), distance, FluidCollisionMode.NEVER, true) == null) {
                return e;
            }
        }
        return null;
    }

    static Vector turn(Vector from, Vector to, double max) {
        double speed = from.length();
        if (speed < 1e-6 || to.lengthSquared() < 1e-9) {
            return from;
        }
        Vector a = from.clone().normalize();
        Vector b = to.clone().normalize();
        double angle = Math.acos(Math.max(-1D, Math.min(1D, a.dot(b))));
        if (angle <= max) {
            return b.multiply(speed);
        }
        Vector axis = a.getCrossProduct(b);
        if (axis.lengthSquared() < 1e-9) { // exactly behind: any side will do
            axis = Math.abs(a.getY()) < 0.9D ? new Vector(0, 1, 0) : new Vector(1, 0, 0);
        }
        return a.rotateAroundAxis(axis.normalize(), max).multiply(speed);
    }

    private void comeBack() {
        returning = true;
        done.clear(); // the way home hits once more
        pierce = Math.max(pierce, mode.pierce);
    }

    private boolean loaded(Location to) {
        int x = to.getBlockX() >> 4;
        int z = to.getBlockZ() >> 4;
        int ox = at.getBlockX() >> 4;
        int oz = at.getBlockZ() >> 4;
        return world.isChunkLoaded(x, z) && world.isChunkLoaded(ox, z) && world.isChunkLoaded(x, oz) && world.isChunkLoaded(ox, oz);
    }

    private void travel(double length) {
        Vector dir = velocity.clone().normalize();
        RayTraceResult wall = returning ? null : world.rayTraceBlocks(at, dir, length, FluidCollisionMode.NEVER, true);
        double free = wall == null ? length : wall.getHitPosition().distance(at.toVector());
        for (Hit h : entities(dir, free)) {
            draw(dir, 0, h.distance);
            Location point = at.clone().add(dir.clone().multiply(h.distance));
            if (hitEntity(h.entity, point)) {
                return;
            }
        }
        draw(dir, 0, free);
        if (wall == null) {
            at.add(dir.multiply(length));
            return;
        }
        Block block = wall.getHitBlock();
        if (block == null) {
            at.add(dir.multiply(length));
            return;
        }
        if (pass > 0) {
            drill(dir, free, block);
            return;
        }
        hitBlock(block, wall.getHitBlockFace(), dir, free);
    }

    private List<Hit> entities(Vector dir, double length) {
        Vector start = at.toVector();
        Vector stop = start.clone().add(dir.clone().multiply(length));
        BoundingBox area = BoundingBox.of(start, stop).expand(mode.size + 1D);
        List<Hit> out = new ArrayList<>();
        for (Entity e : world.getNearbyEntities(area)) {
            if (!(e instanceof LivingEntity) || done.contains(e.getUniqueId())
                    || !plugin.combat().matches(base.shooter, (LivingEntity) e, mode.hits)) {
                continue;
            }
            BoundingBox box = e.getBoundingBox().expand(mode.size);
            RayTraceResult r = box.contains(start) ? null : box.rayTrace(start, dir, length);
            if (r != null) {
                out.add(new Hit((LivingEntity) e, r.getHitPosition().distance(start)));
            } else if (box.contains(start)) {
                out.add(new Hit((LivingEntity) e, 0D));
            }
        }
        out.sort(java.util.Comparator.comparingDouble(h -> h.distance));
        return out;
    }

    /** @return true when the flight is over or the projectile is stuck */
    private boolean hitEntity(LivingEntity target, Location point) {
        BowHitEvent event = new BowHitEvent(base.shooter, base.root.id, target, null, directDamage);
        plugin.getServer().getPluginManager().callEvent(event);
        done.add(target.getUniqueId());
        if (event.isCancelled()) {
            return false;
        }
        Context c = base.copy(point, velocity);
        c.target = target;
        boolean friend = mode.hits != Mode.Hits.ENEMIES && plugin.combat().isAlly(base.shooter, target);
        if (friend || c.hurt(target, event.getDamage())) {
            if (!friend && base.flame) {
                target.setFireTicks(Math.max(target.getFireTicks(), 100));
            }
            Vector flat = velocity.clone().setY(0);
            if (!friend && base.punch > 0 && flat.lengthSquared() > 1e-6) {
                target.setVelocity(target.getVelocity().add(flat.normalize().multiply(0.6D * base.punch)).setY(0.25D));
            }
            plugin.effects().run(mode.actions("on-hit-entity"), c);
            if (!friend) {
                plugin.shooter().hitFeedback(base.shooter, base.root);
            }
            if (mode.stick > 0 && !target.isDead()) {
                at.setX(point.getX());
                at.setY(point.getY());
                at.setZ(point.getZ());
                stuck = mode.stick;
                stuckTo = target;
                return true;
            }
        }
        if (pierce-- > 0) {
            return false;
        }
        end();
        return true;
    }

    private void hitBlock(Block block, BlockFace face, Vector dir, double free) {
        at.add(dir.clone().multiply(Math.max(0D, free - 0.05D)));
        BowHitEvent event = new BowHitEvent(base.shooter, base.root.id, null, block, 0D);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            end();
            return;
        }
        Context c = base.copy(at, velocity);
        c.block = block;
        plugin.effects().run(mode.actions("on-hit-block"), c);
        if (bounces > 0) {
            bounces--;
            done.clear();
            Vector normal = face == null ? dir.clone().multiply(-1) : face.getDirection();
            velocity.subtract(normal.clone().multiply(2D * velocity.dot(normal))).multiply(mode.bounceLoss);
            at.add(normal.multiply(0.05D));
        } else if (mode.returnAfter > 0) {
            comeBack();
        } else if (mode.stick > 0) {
            stuck = mode.stick;
            carrier.move(at, dir.multiply(1e-3));
        } else {
            end();
        }
    }

    /** Through the blocks to the free space behind them, or stop inside when the wall is too thick. */
    private void drill(Vector dir, double free, Block first) {
        Location p = at.clone().add(dir.clone().multiply(free + 0.01D));
        Vector small = dir.clone().multiply(0.1D);
        Block last = null;
        for (int i = 0; i < 400; i++) {
            if (!plugin.sched().owns(p) || !world.isChunkLoaded(p.getBlockX() >> 4, p.getBlockZ() >> 4)) {
                end();
                return;
            }
            Block b = p.getBlock();
            if (b.isPassable()) {
                at.setX(p.getX());
                at.setY(p.getY());
                at.setZ(p.getZ());
                Compat.spawn(world, Compat.particle("crit"), at, 6, 0.1, 0.1, mode.rgb);
                return;
            }
            if (!b.equals(last)) {
                last = b;
                if (pass-- <= 0) {
                    pass = 0;
                    hitBlock(first, null, dir, free);
                    return;
                }
            }
            p.add(small);
        }
        end();
    }

    private void stay() {
        if (stuckTo != null) {
            if (!stuckTo.isValid() || !plugin.sched().owns(stuckTo) || !stuckTo.getWorld().equals(world)) {
                stuckTo = null;
            } else {
                Location m = Combat.middle(stuckTo);
                at.setX(m.getX());
                at.setY(m.getY());
                at.setZ(m.getZ());
            }
        }
        if (stuck-- <= 0) {
            expire();
            return;
        }
        carrier.move(at, new Vector(0, stuckTo == null ? 0 : 1e-3, 0));
        for (ActionSpec a : mode.actions("on-fly")) {
            if (stuck % a.params.integer("every", 4, 1, 1200) == 0) {
                plugin.effects().run(a, now());
            }
        }
    }

    private void expire() {
        Context c = now();
        if (stuckTo != null) {
            c.target = stuckTo;
        }
        plugin.effects().run(mode.actions("on-expire"), c);
        end();
    }

    private void draw(Vector dir, double from, double to) {
        if (trail == null || mode.trailCount == 0) {
            return;
        }
        for (double d = from; d < to; d += 0.6D) {
            Compat.spawn(world, trail, at.clone().add(dir.clone().multiply(d)), mode.trailCount, mode.trailSpread, 0D, mode.rgb);
        }
    }
}
