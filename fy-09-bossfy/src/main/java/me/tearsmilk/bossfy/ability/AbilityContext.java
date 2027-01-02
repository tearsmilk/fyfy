package me.tearsmilk.bossfy.ability;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.boss.AbilitySlot;
import me.tearsmilk.bossfy.boss.BossBody;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.Hit;
import me.tearsmilk.bossfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * One cast of an ability: everything it may do to the world. All methods are for the thread of the
 * arena, that is for cast() and for code planned with {@link #later} and {@link #repeat}; there every
 * target, block and entity of the arena may be touched directly, on Folia too. Never use the Bukkit
 * scheduler in an ability.
 *
 * <p>A cast is open until nothing is planned any more, or until the phase changes or the fight ends,
 * whichever comes first. Then planned code is dropped and the {@link #onClose} actions run, once.
 */
public final class AbilityContext {

    private final BossFyPlugin plugin;
    private final Fight fight;
    private final AbilitySlot slot;
    private final Player target;
    private final List<Runnable> closers = new ArrayList<>();
    private boolean open = true;
    private boolean kept;
    private int planned;

    public AbilityContext(BossFyPlugin plugin, Fight fight, AbilitySlot slot, Player target) {
        this.plugin = plugin;
        this.fight = fight;
        this.slot = slot;
        this.target = target;
    }

    // ---------------------------------------------------------------- the fight

    public BossFyPlugin plugin() {
        return plugin;
    }

    public Fight fight() {
        return fight;
    }

    public AbilitySlot slot() {
        return slot;
    }

    public Arena arena() {
        return fight.arena;
    }

    public BossBody boss() {
        return fight.body();
    }

    /** Where the boss stands now. */
    public Location bossAt() {
        return fight.body().location();
    }

    public Random random() {
        return fight.random();
    }

    /** Ticks since the boss appeared. */
    public long tick() {
        return fight.tick();
    }

    /** RGB of the boss, the usual colour of its warnings. */
    public int[] color() {
        return fight.type.color;
    }

    // ---------------------------------------------------------------- time

    public boolean open() {
        return open;
    }

    /** Dropped when the cast is closed before. */
    public void later(int ticks, Runnable task) {
        if (open) {
            planned++;
            fight.plan(this, Math.max(1, ticks), task);
        }
    }

    /** The task gets 0, 1, 2... First run after one period. */
    public void repeat(int period, int times, IntConsumer task) {
        step(Math.max(1, period), times, 0, task);
    }

    private void step(int period, int times, int n, IntConsumer task) {
        if (n < times) {
            later(period, () -> {
                task.accept(n);
                step(period, times, n + 1, task);
            });
        }
    }

    /** Runs once when the cast closes, for whatever reason. */
    public void onClose(Runnable task) {
        closers.add(task);
    }

    /** Stay open without plans until the phase changes, the fight ends or {@link #close} is called. */
    public void keep() {
        kept = true;
    }

    public void close() {
        if (open) {
            open = false;
            fight.closed(this);
            for (Runnable r : closers) {
                try {
                    r.run();
                } catch (RuntimeException | LinkageError e) {
                    fight.abilityError(slot, e);
                }
            }
        }
    }

    /** For {@link Fight} only: a planned task has run, or cast() has returned. */
    public void settle(boolean task) {
        if (task) {
            planned--;
        }
        if (planned <= 0 && !kept) {
            close();
        }
    }

    // ---------------------------------------------------------------- the boss

    /** The boss chooses no other ability for so long. Call it from cast(). */
    public void busy(int ticks) {
        fight.busy(ticks);
    }

    /** The boss stands still. */
    public void hold(int ticks) {
        fight.body().hold(ticks);
    }

    /** @return the health really restored; shares of all players shrink accordingly */
    public double heal(double health) {
        return fight.heal(health);
    }

    /** Every hit on the boss goes through the filter until the cast closes. */
    public void filter(Hit.Filter filter) {
        fight.addFilter(filter);
        onClose(() -> fight.removeFilter(filter));
    }

    // ---------------------------------------------------------------- players

    /** The chosen target if it still can be hit, otherwise the nearest one. Null when nobody is there. */
    public Player target() {
        return target != null && fight.canTarget(target) ? target : nearest(bossAt());
    }

    /** Everybody who can be hit now: alive, in the arena, not in creative. */
    public List<Player> targets() {
        return fight.targets();
    }

    public Player nearest(Location to) {
        return targets().stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(to))).orElse(null);
    }

    public List<Player> inside(Area area) {
        List<Player> out = targets();
        out.removeIf(p -> !area.contains(p.getLocation()));
        return out;
    }

    /**
     * Damage before the armour of the player; the multipliers of the phase and of the arena are added here.
     *
     * @return false when the hit was refused by the server or another plugin
     */
    public boolean damage(Player player, double amount) {
        return fight.hurt(player, amount, 0, null);
    }

    /** Damage and a push away from the point. */
    public boolean damage(Player player, double amount, double push, Location from) {
        return fight.hurt(player, amount, push, from);
    }

    /** Everybody in the area. @return who was hit */
    public List<Player> hit(Area area, double amount, double push) {
        List<Player> out = inside(area);
        out.removeIf(p -> !damage(p, amount, push, area.center));
        return out;
    }

    /** @param effect current name, "slowness", "blindness"... Unknown ones are ignored. */
    public void effect(Player player, String effect, int ticks, int level) {
        PotionEffectType type = Compat.effect(effect);
        if (type != null && fight.canTarget(player)) {
            player.addPotionEffect(new PotionEffect(type, ticks, Math.max(0, level - 1), false, true));
        }
    }

    public void ignite(Player player, int ticks) {
        if (fight.canTarget(player)) {
            player.setFireTicks(Math.max(player.getFireTicks(), ticks));
        }
    }

    /** Set the speed of a player; numbers above 4 are cut because the server refuses them. */
    public void push(Player player, Vector velocity) {
        if (fight.canTarget(player)) {
            player.setVelocity(new Vector(cut(velocity.getX()), cut(velocity.getY()), cut(velocity.getZ())));
        }
    }

    private static double cut(double v) {
        return Double.isNaN(v) ? 0 : Math.max(-3.9, Math.min(3.9, v));
    }

    /** Moves a player inside the arena; places outside are moved in. */
    public void teleport(Player player, Location to) {
        if (fight.canTarget(player)) {
            Location l = fight.arena.clamp(to, 0.5);
            l.setYaw(player.getLocation().getYaw());
            l.setPitch(player.getLocation().getPitch());
            Compat.teleport(player, l);
        }
    }

    /** Text in the chat of everybody in the arena. Colour tags and {boss}, {phase}, {health} work. */
    public void say(String text) {
        fight.say(text);
    }

    // ---------------------------------------------------------------- places

    /** The floor under (or just above) a point, or null when there is none within 12 blocks. */
    public Location floor(Location at) {
        return fight.floor(at);
    }

    /** A random place the boss can walk to, not farther than this from the point; the nearest found otherwise. */
    public Location place(Location around, double min, double max) {
        return fight.place(around, min, max);
    }

    public Location clamp(Location at, double margin) {
        return fight.arena.clamp(at, margin);
    }

    // ---------------------------------------------------------------- looks

    /** Draw the area for some time, then run the code (if the cast is still open). Any strong attack starts with this. */
    public void warn(Area area, int ticks, int[] rgb, Runnable then) {
        List<Location> border = onFloor(area.outline(0.6));
        List<Location> inside = onFloor(area.fill(1.6));
        int rounds = Math.max(1, ticks / 4);
        draw(border, rgb, 1);
        repeat(4, rounds, i -> {
            draw(border, rgb, 1);
            double progress = (i + 1D) / rounds; // the inside fills up: full means now
            for (Location l : inside) {
                if (random().nextDouble() < progress * 0.7) {
                    dust(l, rgb, 1);
                }
            }
            if (i % 2 == 0) {
                sound(area.center, "block.note_block.hat", 1, (float) (0.6 + progress));
            }
        });
        later(Math.max(1, ticks), then);
    }

    public void warn(Area area, int ticks, Runnable then) {
        warn(area, ticks, color(), then);
    }

    private List<Location> onFloor(List<Location> points) {
        List<Location> out = new ArrayList<>();
        for (Location l : points) {
            Location f = floor(l);
            if (f != null) {
                out.add(f.add(0, 0.15, 0));
            }
        }
        return out;
    }

    private void draw(List<Location> points, int[] rgb, int count) {
        points.forEach(p -> dust(p, rgb, count));
    }

    public void dust(Location at, int[] rgb, int count) {
        at.getWorld().spawnParticle(Compat.particle("dust"), at, count, 0, 0, 0, 0,
                new Particle.DustOptions(org.bukkit.Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.4f), true);
    }

    /** @param name current particle name; ones the server does not have, or which need extra data, become dust of the boss */
    public void particle(String name, Location at, int count, double spread, double speed) {
        Particle p = Compat.particle(name);
        Compat.spawn(at.getWorld(), p == null ? Compat.particle("dust") : p, at, count, spread, speed, color());
    }

    /** A line of dust between two points. */
    public void beam(Location from, Location to, int[] rgb, double step) {
        Vector v = to.toVector().subtract(from.toVector());
        double length = v.length();
        if (length > 0.01) {
            v.multiply(1 / length);
            for (double d = 0; d <= length; d += step) {
                dust(from.clone().add(v.clone().multiply(d)), rgb, 1);
            }
        }
    }

    /** @param key "entity.blaze.shoot" */
    public void sound(Location at, String key, float volume, float pitch) {
        Compat.sound(at, key, volume, pitch);
    }

    // ---------------------------------------------------------------- things

    /**
     * A flying particle shot. It is moved here tick by tick, so nothing is left in the world and other plugins do not
     * touch it.
     *
     * @param speed   blocks per tick
     * @param gravity taken from the vertical speed every tick
     * @param homing  0 flies straight, 0.1 turns gently to the nearest player, 1 always finds him
     * @param onHit   gets the player that was touched; the shot is gone then
     * @param onEnd   gets the place where it met a block or ran out of time; may be null
     */
    public void bolt(Location from, Vector direction, double speed, double gravity, double radius, double homing, int life,
                     int[] rgb, Consumer<Player> onHit, Consumer<Location> onEnd) {
        Location at = from.clone();
        Vector v = direction.clone();
        if (v.lengthSquared() < 1e-9) {
            v = new Vector(0, 0, 1);
        }
        fly(at, v.normalize().multiply(speed), gravity, radius, homing, life, rgb, onHit, onEnd);
    }

    private void fly(Location at, Vector v, double gravity, double radius, double homing, int life, int[] rgb,
                     Consumer<Player> onHit, Consumer<Location> onEnd) {
        later(1, () -> {
            Player near = homing > 0 ? nearest(at) : null;
            if (near != null) {
                Vector to = near.getLocation().add(0, 1, 0).toVector().subtract(at.toVector());
                if (to.lengthSquared() > 0.01) {
                    double speed = v.length();
                    v.multiply(1 - homing).add(to.normalize().multiply(speed * homing));
                    if (v.lengthSquared() > 1e-9) {
                        v.normalize().multiply(speed);
                    }
                }
            }
            v.setY(v.getY() - gravity);
            int steps = Math.max(1, (int) Math.ceil(v.length() / 0.4));
            Vector part = v.clone().multiply(1D / steps);
            List<Player> around = targets();
            for (int i = 0; i < steps; i++) {
                at.add(part);
                if (!fight.arena.contains(at) || !at.getBlock().isPassable()) {
                    if (onEnd != null) {
                        onEnd.accept(at.clone().subtract(part));
                    }
                    return;
                }
                for (Player p : around) {
                    if (p.getBoundingBox().expand(radius).contains(at.toVector())) {
                        onHit.accept(p);
                        return;
                    }
                }
            }
            dust(at, rgb, 2);
            if (life > 1) {
                fly(at, v, gravity, radius, homing, life - 1, rgb, onHit, onEnd);
            } else if (onEnd != null) {
                onEnd.accept(at);
            }
        });
    }

    /**
     * Blocks for a time. The original is written to disk before the change, so it comes back after a crash too;
     * because of that the blocks appear one or two ticks later. Chests, signs and other blocks with data are skipped.
     */
    public void blocks(Map<Location, BlockData> blocks, int ticks) {
        fight.tempBlocks(blocks, ticks);
    }

    /** Take back the blocks this fight has placed at these points before their time. */
    public void restore(java.util.Collection<Location> blocks) {
        fight.restoreBlocks(blocks);
    }

    /**
     * A mob on the side of the boss. It stays until it is killed or the fight ends; its drops are removed, hits on it
     * do not count as damage to the boss.
     *
     * @param damage of its melee hits and arrows, before armour
     * @return null when the server refused it or the limit of guards is reached
     */
    public LivingEntity guard(Location at, EntityType type, String name, double health, double damage) {
        return fight.guard(at, type, name, health, damage);
    }

    /** Living guards of this fight. */
    public List<LivingEntity> guards() {
        return fight.guards();
    }

    /**
     * Something players can break: a totem, a crystal, a clone. Removed when the cast closes.
     *
     * @param health   in the same units as the health of the boss
     * @param onBroken gets who dealt the last hit
     * @return null when the server refused it
     */
    public Breakable breakable(Location at, EntityType type, String name, double health, Consumer<Player> onBroken) {
        Breakable b = fight.breakable(at, type, name, health, onBroken);
        if (b != null) {
            onClose(b::remove);
        }
        return b;
    }

    /** An entity for looks only: nobody can touch it. Removed when the cast closes. Null when the server refused it. */
    public Entity prop(Location at, EntityType type) {
        Entity e = fight.prop(at, type);
        if (e != null) {
            onClose(e::remove);
        }
        return e;
    }
}
