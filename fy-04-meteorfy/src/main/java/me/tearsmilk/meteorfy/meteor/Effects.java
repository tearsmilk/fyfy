package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** The visible flight and the impact. Nothing here changes a block. */
public final class Effects implements Listener {

    /** Moving blocks of a big body: enough for its whole outside. */
    private static final int BODY = 220;

    private final MeteorFyPlugin plugin;
    private final NamespacedKey key;

    public Effects(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "body");
    }

    /** @param landed runs on the thread that owns the landing area, after the flight */
    public void fall(Meteor m, int ticks, Runnable landed) {
        Site s = m.site;
        Location to = s.at(Math.max(1, s.form.center));
        double height = Math.max(10, plugin.getConfig().getDouble("fall.height", 70));
        double side = Math.max(0, Math.min(200, plugin.getConfig().getDouble("fall.side", 40)));
        double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
        Location from = to.clone().add(Math.cos(angle) * side, height, Math.sin(angle) * side);
        from.setY(Math.min(from.getY(), s.world.getMaxHeight() - 3));
        Vector step = to.toVector().subtract(from.toVector()).multiply(1D / ticks);
        // Only where chunks are loaded: with nobody near there is nothing to show, and nothing is loaded for it.
        plugin.sched().regionLater(from, () -> body(m, from, step, ticks), 1L);
        for (int t = 2; t < ticks; t += 2) {
            Location at = from.clone().add(step.clone().multiply(t));
            boolean loud = t % 10 == 0;
            plugin.sched().regionLater(at, () -> trail(m, at, loud), t);
        }
        plugin.sched().regionLater(s.at(0), landed, ticks + 1L);
    }

    private static boolean loaded(Location at) {
        return at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    private void body(Meteor m, Location from, Vector step, int ticks) {
        if (m.state() != Meteor.State.FALLING || !loaded(from) || !plugin.getConfig().getBoolean("fall.body", true)) {
            return;
        }
        Random random = ThreadLocalRandom.current();
        for (int[] c : m.site.form.small(m.site.form.size >= 7 ? BODY : 70, random)) {
            Location at = from.clone().add(c[0], c[1], c[2]);
            if (!loaded(at) || !plugin.sched().owns(at)) {
                continue;
            }
            FallingBlock b = block(m, at, c[3] == 1 ? m.type.core.pick(random) : m.type.shell.pick(random), ticks * 2);
            b.setGravity(false);
            b.setVelocity(step);
            push(m, b, step, ticks - 1);
        }
    }

    /** A falling block that never becomes a real one, hurts nobody and is not saved. */
    private FallingBlock block(Meteor m, Location at, Material material, int fire) {
        FallingBlock b = at.getWorld().spawnFallingBlock(at, material.createBlockData());
        b.setDropItem(false);
        b.setHurtEntities(false);
        b.setPersistent(false);
        b.setInvulnerable(true);
        b.setFireTicks(fire);
        b.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
        return b;
    }

    /** One piece flies from the crater to its place. @return after how many ticks it is there */
    public int fly(Meteor m, Pieces.Piece p) {
        Random random = ThreadLocalRandom.current();
        Location middle = m.site.at(m.site.form.center + 1);
        Vector way = p.at.toVector().subtract(middle.toVector()).setY(0);
        Location from = middle.clone().add(way.clone().normalize().multiply(m.site.form.radius + 1.0));
        from.setY(m.site.y + Math.max(2, m.site.form.top * 0.6));
        int ticks = 16 + (int) (way.length() * 0.7) + random.nextInt(8);
        if (!loaded(from) || !plugin.sched().owns(from)) {
            return ticks;
        }
        int blocks = Math.min(7, 2 + p.cells.size() / 4);
        for (int i = 0; i < blocks; i++) {
            Vector spread = new Vector(random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5).multiply(1.6);
            launch(m, from.clone().add(spread), p.at.clone().add(spread), ticks);
        }
        for (int i = 0; i < 2; i++) { // crumbs that leave nothing
            launch(m, from, p.at.clone().add(random.nextInt(9) - 4, -2, random.nextInt(9) - 4), ticks + random.nextInt(8));
        }
        return ticks;
    }

    private void launch(Meteor m, Location from, Location to, int ticks) {
        Random random = ThreadLocalRandom.current();
        FallingBlock b = block(m, from, (random.nextInt(4) == 0 ? m.type.core : m.type.shell).pick(random), ticks + 20);
        b.setVelocity(arc(to.toVector().subtract(from.toVector()), ticks));
        smoke(m, b, ticks);
    }

    /** Start velocity of a falling block that has to be at this offset after so many ticks. */
    static Vector arc(Vector offset, int ticks) {
        double carried = 0; // what one unit of start velocity becomes
        double fallen = 0;
        double share = 1;
        double speed = 0;
        for (int i = 0; i < ticks; i++) {
            speed -= 0.04;
            fallen += speed;
            carried += share;
            speed *= 0.98;
            share *= 0.98;
        }
        return new Vector(offset.getX() / carried, (offset.getY() - fallen) / carried, offset.getZ() / carried);
    }

    private void smoke(Meteor m, FallingBlock b, int left) {
        plugin.sched().entityLater(b, () -> {
            if (!b.isValid()) {
                return;
            }
            if (left <= 2 || m.state() != Meteor.State.LANDED) {
                b.remove();
                return;
            }
            Compat.spawn(b.getWorld(), Compat.particle("flame"), b.getLocation(), 2, 0.2, 0.01, m.type.color);
            Compat.spawn(b.getWorld(), Compat.particle("smoke"), b.getLocation(), 2, 0.2, 0.01, m.type.color);
            smoke(m, b, left - 2);
        }, 2L);
    }

    public void land(Meteor m, Pieces.Piece p) {
        Compat.spawn(p.at.getWorld(), Compat.particle("explosion"), p.at, 1, 0, 0, m.type.color);
        Compat.spawn(p.at.getWorld(), Compat.particle("large_smoke"), p.at, 15, 0.8, 0.02, m.type.color);
        Compat.spawn(p.at.getWorld(), Compat.particle("lava"), p.at, 8, 0.6, 0, m.type.color);
        Compat.sound(p.at, plugin.getConfig().getString("sounds.impact", ""), 1.5f, 1.4f);
    }

    /** The velocity is renewed every tick, otherwise drag bends the path. */
    private void push(Meteor m, FallingBlock b, Vector step, int left) {
        plugin.sched().entityLater(b, () -> {
            if (!b.isValid()) {
                return;
            }
            if (left <= -200 || m.state() != Meteor.State.FALLING) {
                b.remove();
                return;
            }
            b.setVelocity(left > 0 ? step : new Vector()); // it waits over the crater until the real body is there
            push(m, b, step, left - 1);
        }, 1L);
    }

    private void trail(Meteor m, Location at, boolean loud) {
        if (m.state() != Meteor.State.FALLING || !loaded(at)) {
            return;
        }
        double wide = Math.max(1, m.site.form.radius / 10D);
        Compat.spawn(at.getWorld(), Compat.particle("flame"), at, (int) (25 * wide), 0.7 * wide, 0.03, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("large_smoke"), at, (int) (10 * wide), 0.6 * wide, 0.02, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle(m.type.trail), at, (int) (10 * wide), 0.8 * wide, 0.02, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("dust"), at, (int) (10 * wide), 0.8 * wide, 0, m.type.color);
        if (loud) {
            Compat.sound(at, plugin.getConfig().getString("sounds.fall", ""), 6f, 0.6f);
        }
    }

    public void impact(Meteor m) {
        Location at = m.site.at(1.5);
        Compat.spawn(at.getWorld(), Compat.particle("explosion_emitter"), at, 4, 2, 0, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("lava"), at, 60, 2.5, 0, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("large_smoke"), at, 120, 3, 0.05, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("dust"), at, 80, 3.5, 0, m.type.color);
        Compat.sound(at, plugin.getConfig().getString("sounds.impact", ""), 8f, 0.7f);
        double size = Math.max(1, m.site.form.radius / 3.5);
        Compat.spawn(at.getWorld(), Compat.particle("explosion_emitter"), at.clone().add(0, m.site.form.center, 0), (int) (3 * size), 1.5 * size, 0, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("large_smoke"), at, (int) (80 * size), 2.5 * size, 0.06, m.type.color);
    }

    /** @param hit players who stood where the body is now */
    public void hit(Meteor m, Set<UUID> hit) {
        Location at = m.site.at(1.5);
        double radius = plugin.getConfig().getDouble("impact.radius", 8) + Math.max(0, m.site.form.radius - 3);
        double damage = plugin.getConfig().getDouble("impact.damage", 6);
        double push = plugin.getConfig().getDouble("impact.knockback", 1.2);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || !p.getWorld().equals(at.getWorld())) {
                    return;
                }
                double distance = p.getLocation().distance(at);
                if (distance > radius) {
                    return;
                }
                double force = hit.contains(p.getUniqueId()) ? 1 : 1 - distance / (radius + 1);
                if (damage > 0 && p.getGameMode() != GameMode.CREATIVE) {
                    p.damage(damage * force);
                }
                if (push > 0) {
                    Vector away = p.getLocation().toVector().subtract(at.toVector()).setY(0);
                    away = away.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : away.normalize();
                    p.setVelocity(away.multiply(push * force).setY(0.4 + 0.5 * force));
                }
            });
        }
    }

    private boolean isBody(Entity e) {
        return e instanceof FallingBlock && e.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    /** A body block that touched a hill must not become a real block. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLand(EntityChangeBlockEvent event) {
        if (isBody(event.getEntity())) {
            event.setCancelled(true);
            event.getEntity().remove();
        }
    }
}
