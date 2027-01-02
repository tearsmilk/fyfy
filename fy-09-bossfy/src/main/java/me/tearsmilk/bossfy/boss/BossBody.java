package me.tearsmilk.bossfy.boss;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.fight.Entities;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The entity of a boss: how it looks, walks, hits and stays in the arena. Its health lives in the
 * {@link DamageLedger} of the fight, the entity only shows it, so a body that another plugin has
 * removed is simply replaced. Everything runs on the thread of the arena.
 */
public final class BossBody {

    private static final int LOST_AFTER = 40;

    private final BossFyPlugin plugin;
    private final Fight fight;
    private final BossType type;
    private final Arena arena;
    private final List<Appearance> looks = new ArrayList<>();

    private LivingEntity entity;
    /** The last place inside the arena where it stood well. */
    private Location good;
    private int gone;
    private int respawns;
    private long heldUntil;
    private long nextAttack;
    private Vector pushed;
    private long pushedUntil;
    private Player target;
    private long targetUntil;
    private double speed = 1;
    private int inWall;
    private boolean led;
    private int lag;
    private double lastGap;
    /** Seconds without a hit in reach and without getting away from the anchor. */
    private int stuck;
    private Location anchor;
    private double name = -1;

    public BossBody(BossFyPlugin plugin, Fight fight) {
        this.plugin = plugin;
        this.fight = fight;
        this.type = fight.type;
        this.arena = fight.arena;
        this.good = arena.bossSpot();
        for (Appearance.Factory f : type.looks) {
            looks.add(f.create());
        }
    }

    /** The entity now; it is another one after a replacement, so do not keep it. Null before the first spawn. */
    public LivingEntity entity() {
        return entity;
    }

    /** Feet of the boss; the last good place while the entity is between two places. */
    public Location location() {
        return entity != null && entity.isValid() ? entity.getLocation() : good.clone();
    }

    /** Middle of the body, where shots and beams begin. */
    public Location middle() {
        return location().add(0, entity == null ? 1 : entity.getHeight() * 0.65, 0);
    }

    public double halfWidth() {
        return entity == null ? 0.5 : entity.getWidth() / 2;
    }

    public boolean valid() {
        return entity != null && entity.isValid();
    }

    /** Whom it walks to and hits; may be null. */
    public Player target() {
        return target != null && fight.canTarget(target) ? target : null;
    }

    /** Chase this player for a while. */
    public void aggro(Player player, int ticks) {
        target = player;
        targetUntil = fight.tick() + ticks;
    }

    /** Stand still for so long. */
    public void hold(int ticks) {
        heldUntil = Math.max(heldUntil, fight.tick() + ticks);
        speed();
    }

    public boolean held() {
        return fight.tick() < heldUntil;
    }

    /** Move with this speed (blocks per tick) for so long: charges, leaps. Walls stop it, the arena does not let it out. */
    public void push(Vector velocity, int ticks) {
        pushed = velocity.clone();
        pushedUntil = fight.tick() + ticks;
    }

    public void stopPush() {
        pushed = null;
        if (valid()) {
            entity.setVelocity(new Vector(0, Math.min(0, entity.getVelocity().getY()), 0));
        }
    }

    public boolean pushed() {
        return pushed != null;
    }

    /** Appear in another place of the arena. */
    public void teleport(Location to) {
        Location l = arena.clamp(to, Math.min(2, halfWidth() + 0.3));
        good = l.clone();
        stuck = 0;
        anchor = null;
        if (valid()) {
            entity.setVelocity(new Vector());
            Compat.teleport(entity, l);
        }
    }

    public void face(Location at) {
        if (valid()) {
            Vector v = at.toVector().subtract(entity.getLocation().toVector());
            if (v.getX() * v.getX() + v.getZ() * v.getZ() > 0.01) {
                Location l = new Location(null, 0, 0, 0).setDirection(v);
                entity.setRotation(l.getYaw(), Math.max(-40, Math.min(40, l.getPitch())));
            }
        }
    }

    /** Mark an entity as a part of this fight: it is protected, not saved, and removed if the fight is gone. */
    public void own(Entity part) {
        plugin.entities().mark(part, fight.id, Entities.Role.PART);
    }

    /** @return false when the server refused the entity */
    public boolean spawn(Location at) {
        Entity e = plugin.entities().spawn(at, type.entity, fight.id, Entities.Role.BOSS);
        if (!(e instanceof LivingEntity)) {
            e.remove();
            return false;
        }
        entity = (LivingEntity) e;
        good = at.clone();
        gone = 0;
        dress();
        for (Appearance a : looks) {
            try {
                a.attach(this, entity);
            } catch (RuntimeException | LinkageError ex) {
                plugin.trouble("Look of the boss " + type.id, ex);
            }
        }
        return true;
    }

    private void dress() {
        LivingEntity e = entity;
        if (e instanceof Slime) {
            ((Slime) e).setSize(Math.max(1, (int) Math.round(type.size * 2))); // also resets its attributes
        } else if (e instanceof Phantom) {
            ((Phantom) e).setSize((int) Math.round(type.size * 2));
        } else {
            Compat.attribute(e, "SCALE", type.size);
        }
        if (e instanceof Ageable) {
            if (type.baby) {
                ((Ageable) e).setBaby();
            } else {
                ((Ageable) e).setAdult();
            }
        }
        if (e instanceof Boss && ((Boss) e).getBossBar() != null) {
            ((Boss) e).getBossBar().setVisible(false);
        }
        try { // piglins and hoglins would turn into zombies outside the nether
            e.getClass().getMethod("setImmuneToZombification", boolean.class).invoke(e, true);
        } catch (ReflectiveOperationException ignored) {
            // another mob
        }
        Compat.attribute(e, "MAX_HEALTH", 1024);
        e.setHealth(real());
        Compat.attribute(e, "ARMOR", type.armor);
        Compat.attribute(e, "ARMOR_TOUGHNESS", type.toughness);
        Compat.attribute(e, "KNOCKBACK_RESISTANCE", type.movement == BossType.Movement.STATIC ? 1 : type.knockbackResistance);
        Compat.attribute(e, "FOLLOW_RANGE", 64);
        Compat.attribute(e, "SPAWN_REINFORCEMENTS", 0);
        e.setGlowing(type.glowing);
        e.setSilent(type.silent);
        name = -1;
        rename();
        e.setCustomNameVisible(true);
        EntityEquipment q = e.getEquipment();
        if (q != null) {
            q.clear();
            for (Map.Entry<String, String> slot : type.equipment.entrySet()) {
                ItemStack item = Items.parse(slot.getValue());
                if (item == null) {
                    continue;
                }
                switch (slot.getKey()) {
                    case "hand": q.setItemInMainHand(item); break;
                    case "off-hand": q.setItemInOffHand(item); break;
                    case "head": q.setHelmet(item); break;
                    case "chest": q.setChestplate(item); break;
                    case "legs": q.setLeggings(item); break;
                    default: q.setBoots(item);
                }
            }
        }
        if (type.movement != BossType.Movement.WALK && e instanceof Mob) {
            ((Mob) e).setAware(false);
            e.setGravity(false);
        }
        speed();
    }

    /** The highest health the entity can show. */
    private double real() {
        double max = Compat.attribute(entity, "MAX_HEALTH");
        return max > 0 ? max : 20;
    }

    /** Just before a counted hit: whatever the hit takes from the entity, it survives. */
    public void brace() {
        entity.setHealth(real());
    }

    public double braceLimit() {
        return real();
    }

    private void speed() {
        if (entity != null) {
            boolean still = held() || type.movement != BossType.Movement.WALK;
            Compat.attribute(entity, "MOVEMENT_SPEED", still ? 0 : type.speed * speed);
        }
    }

    /** Speed multiplier of the phase. */
    public void speed(double multiplier) {
        speed = multiplier;
        speed();
    }

    /** The name without the health, for the death message that the game is about to write; the plate is back at once. */
    public void plainName() {
        if (valid() && plugin.sched().owns(entity)) {
            entity.setCustomName(Messages.name(type.name));
            name = -1;
            plugin.sched().entityLater(entity, () -> {
                if (valid()) {
                    rename();
                }
            }, 1L);
        }
    }

    private void rename() {
        double percent = Math.ceil(fight.ledger.fraction() * 100);
        if (percent != name) {
            name = percent;
            entity.setCustomName(Messages.name(plugin.messages().raw("boss.nameplate", "{boss}"), fight.values()));
        }
    }

    /** Every tick of the fight. @return false when the body is lost for good */
    public boolean tick(long tick) {
        if (!valid()) {
            // A teleport on Folia takes a few ticks, so a missing body is not a lost one at once
            return ++gone < LOST_AFTER || replace();
        }
        gone = 0;
        LivingEntity e = entity;
        e.setHealth(Math.max(0.5, real() * fight.ledger.fraction()));
        if (e.getFireTicks() > 0) {
            e.setFireTicks(0);
        }
        e.setRemainingAir(e.getMaximumAir());
        e.setFallDistance(0);
        if (e.isInsideVehicle()) {
            e.leaveVehicle();
        }
        contain(tick);
        move(tick);
        attack(tick);
        if (tick % 10 == 0) {
            rename();
        }
        for (Appearance a : looks) {
            try {
                a.tick(this, e, tick);
            } catch (RuntimeException | LinkageError ex) {
                plugin.trouble("Look of the boss " + type.id, ex);
            }
        }
        return true;
    }

    private boolean replace() {
        looks.forEach(Appearance::remove);
        if (entity != null) {
            entity.remove();
        }
        if (++respawns > 5) {
            plugin.getLogger().warning("The body of " + type.id + " was removed 5 times by something else, the fight is stopped.");
            return false;
        }
        plugin.getLogger().info("The body of " + type.id + " was removed by something else, it appears again with the same health.");
        return spawn(good);
    }

    // ---------------------------------------------------------------- the arena

    private void contain(long tick) {
        Location at = entity.getLocation();
        double margin = Math.min(0.9, halfWidth());
        boolean inside = arena.contains(at) && at.getX() >= arena.box.minX + margin && at.getX() <= arena.box.maxX + 1 - margin
                && at.getZ() >= arena.box.minZ + margin && at.getZ() <= arena.box.maxZ + 1 - margin;
        if (!inside) {
            pushed = null;
            Location back = arena.contains(good) ? good : arena.bossSpot();
            Location clamped = arena.clamp(at, margin + 0.2);
            boolean sideways = at.getWorld().equals(back.getWorld()) && at.getY() >= arena.box.minY && at.getY() <= arena.box.maxY + 1
                    && clamped.distanceSquared(at) < 9 && free(clamped);
            teleport(sideways ? clamped : back);
            return;
        }
        if (tick % 10 != 0) {
            return;
        }
        Block feet = at.getBlock();
        boolean wall = !feet.getRelative(0, 1, 0).isPassable() || feet.isLiquid();
        inWall = wall ? inWall + 1 : 0;
        if (inWall >= 3) {
            inWall = 0;
            teleport(arena.bossSpot());
        } else if (!wall && type.movement != BossType.Movement.STATIC && free(at) && (entity.isOnGround() || type.movement == BossType.Movement.HOVER)) {
            good = at;
        }
    }

    private static boolean free(Location at) {
        Block b = at.getBlock();
        return b.isPassable() && !b.isLiquid() && b.getRelative(0, 1, 0).isPassable();
    }

    // ---------------------------------------------------------------- walking

    private void move(long tick) {
        if (pushed != null) {
            if (tick >= pushedUntil) {
                stopPush();
            } else {
                Vector v = pushed.clone();
                if (type.movement == BossType.Movement.WALK && v.getY() == 0) {
                    v.setY(Math.min(0, entity.getVelocity().getY())); // falls while it runs
                }
                entity.setVelocity(v);
            }
            return;
        }
        if (tick >= targetUntil || target() == null) {
            target = fight.aggro();
            targetUntil = tick + 60;
        }
        Player to = target();
        if (entity instanceof Mob && type.movement == BossType.Movement.WALK && tick % 5 == 0) {
            Mob mob = (Mob) entity;
            if (mob.getTarget() != to) {
                mob.setTarget(to);
            }
        }
        if (tick == heldUntil) {
            speed();
        }
        if (held()) {
            entity.setVelocity(new Vector(0, type.movement == BossType.Movement.WALK ? Math.min(0, entity.getVelocity().getY()) : 0, 0));
            return;
        }
        if (type.movement == BossType.Movement.STATIC) {
            if (entity.getLocation().distanceSquared(good) > 0.25) {
                teleport(good);
            }
            entity.setVelocity(new Vector());
        } else if (type.movement == BossType.Movement.HOVER) {
            hover(to);
        } else if (to != null) {
            chase(to, tick);
        }
        if (type.movement != BossType.Movement.WALK && to != null && tick % 2 == 0) {
            face(to.getEyeLocation());
        }
    }

    private void hover(Player to) {
        Location at = entity.getLocation();
        Location want = to == null ? arena.bossSpot() : to.getLocation();
        Vector side = at.toVector().subtract(want.toVector()).setY(0);
        double keep = Math.max(1, type.attackReach * 0.7);
        if (side.lengthSquared() > keep * keep) {
            side.normalize().multiply(keep);
        }
        Location floor = fight.floor(at);
        want.add(side).setY(Math.min(arena.box.maxY - entity.getHeight(), (floor == null ? want.getY() : floor.getY()) + type.hoverHeight));
        Vector way = want.toVector().subtract(at.toVector());
        double max = type.speed * speed;
        entity.setVelocity(way.length() > max ? way.normalize().multiply(max) : way.multiply(0.5));
    }

    /**
     * The mind of a monster walks to its target by itself. A mob that does not come closer for two seconds (a peaceful
     * one strolls about as it likes) is led by the plugin from then on.
     */
    private void chase(Player to, long tick) {
        boolean near = near(to);
        if (tick % 5 == 0 && !near && (led && !(entity instanceof Mob && Compat.walk((Mob) entity, to.getLocation(), 1)) || stuck >= 5)) {
            step(to);
        }
        if (tick % 20 != 0) {
            return;
        }
        Location at = entity.getLocation();
        double gap = gap(to);
        if (near || lastGap - gap > 0.4) {
            lag = 0;
        } else if (++lag >= 2) {
            led = true;
        }
        lastGap = gap;
        // walking up and down in a pit is no way out of it, so not every movement counts
        if (near || anchor == null || !anchor.getWorld().equals(at.getWorld()) || anchor.distanceSquared(at) > 36) {
            anchor = at;
            stuck = 0;
        } else {
            stuck++;
        }
        if (stuck >= plugin.getConfig().getInt("anti-cheese.stuck-seconds")) { // a fence, a pit, a roof: nobody is safe behind it
            Location beside = beside(to);
            fight.effect(entity.getLocation(), "entity.enderman.teleport");
            teleport(beside == null ? arena.bossSpot() : beside);
            fight.effect(location(), "entity.enderman.teleport");
        }
    }

    /** A place near the player on his side of the wall; any place near him when he has walled himself in. */
    private Location beside(Player to) {
        Location at = null;
        for (int i = 0; i < 20; i++) {
            Location l = fight.place(to.getLocation(), 0, 5);
            at = l == null ? at : l;
            if (l != null) {
                Vector way = to.getEyeLocation().toVector().subtract(l.toVector().add(new Vector(0, 1.2, 0)));
                if (way.lengthSquared() < 0.01 || l.getWorld().rayTraceBlocks(l.clone().add(0, 1.2, 0), way, way.length(),
                        FluidCollisionMode.NEVER, true) == null) {
                    return l;
                }
            }
        }
        return at;
    }

    /** In reach of the plain hit; on the other side of a wall is not in reach. */
    private boolean near(Player to) {
        return gap(to) <= Math.max(1, type.attackReach) && entity.hasLineOfSight(to);
    }

    /** Horizontal distance between the player and the side of the body. */
    private double gap(Player to) {
        Location a = entity.getLocation();
        Location b = to.getLocation();
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) - halfWidth();
    }

    private void step(Player to) {
        Vector v = to.getLocation().toVector().subtract(entity.getLocation().toVector()).setY(0);
        if (v.lengthSquared() < 0.01) {
            return;
        }
        v.normalize().multiply(Math.min(0.6, type.speed * speed));
        Block ahead = entity.getLocation().add(v.clone().normalize().multiply(halfWidth() + 0.5)).getBlock();
        v.setY(entity.isOnGround() && !ahead.isPassable() ? 0.45 : entity.getVelocity().getY());
        entity.setVelocity(v);
    }

    // ---------------------------------------------------------------- the plain hit

    private void attack(long tick) {
        if (tick < nextAttack || type.attackDamage <= 0 || type.attackReach <= 0 || held() || fight.resting()) {
            return;
        }
        Player best = target();
        if (best == null || !hits(best)) {
            best = null;
            for (Player p : fight.targets()) {
                if (hits(p)) {
                    best = p;
                    break;
                }
            }
        }
        if (best != null) {
            nextAttack = tick + type.attackCooldown;
            entity.swingMainHand();
            Compat.sound(location(), type.sounds.get("attack"), 1, 1);
            fight.hurt(best, type.attackDamage, type.attackKnockback, location());
        }
    }

    private boolean hits(Player p) {
        BoundingBox b = entity.getBoundingBox();
        double dy = Math.max(b.getMinY() - p.getBoundingBox().getMaxY(), p.getBoundingBox().getMinY() - b.getMaxY());
        return gap(p) <= type.attackReach && dy <= type.attackReach * 0.6 && entity.hasLineOfSight(p);
    }

    // ---------------------------------------------------------------- the end

    /** The boss was beaten: the entity falls over like any mob. */
    public void die() {
        looks.forEach(Appearance::remove);
        if (valid()) {
            entity.setCustomNameVisible(false);
            entity.setHealth(0);
        }
    }

    public void remove() {
        for (Appearance a : looks) {
            try {
                a.remove();
            } catch (RuntimeException | LinkageError ex) {
                plugin.trouble("Look of the boss " + type.id, ex);
            }
        }
        if (entity != null) {
            entity.remove();
        }
    }
}
