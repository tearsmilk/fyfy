package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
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
import java.util.concurrent.ThreadLocalRandom;

/** The visible flight and the impact. Nothing here changes a block. */
public final class Effects implements Listener {

    /** The flying body: a small ball of blocks. */
    private static final double[][] BODY = {{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0},
            {0.7, 0.7, 0}, {-0.7, 0.7, 0}, {0, 0.7, 0.7}, {0, 0.7, -0.7}};

    private final MeteorFyPlugin plugin;
    private final NamespacedKey key;

    public Effects(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "body");
    }

    /** @param landed runs on the thread that owns the landing area, after the flight */
    public void fall(Meteor m, int ticks, Runnable landed) {
        Site s = m.site;
        Location to = s.at(Math.max(1, Shape.center(m.type)));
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
        for (int i = 0; i < BODY.length; i++) {
            Location at = from.clone().add(BODY[i][0], BODY[i][1], BODY[i][2]);
            if (!loaded(at) || !plugin.sched().owns(at)) {
                continue;
            }
            FallingBlock b = at.getWorld().spawnFallingBlock(at, (i == 0 ? m.type.core : m.type.shell).pick(random).createBlockData());
            b.setGravity(false);
            b.setDropItem(false);
            b.setHurtEntities(false);
            b.setPersistent(false);
            b.setInvulnerable(true);
            b.setFireTicks(ticks * 2);
            b.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
            b.setVelocity(step);
            push(m, b, step, ticks - 1);
        }
    }

    /** The velocity is renewed every tick, otherwise drag bends the path. */
    private void push(Meteor m, FallingBlock b, Vector step, int left) {
        plugin.sched().entityLater(b, () -> {
            if (!b.isValid()) {
                return;
            }
            if (left <= 0 || m.state() != Meteor.State.FALLING) {
                b.remove();
                return;
            }
            b.setVelocity(step);
            push(m, b, step, left - 1);
        }, 1L);
    }

    private void trail(Meteor m, Location at, boolean loud) {
        if (m.state() != Meteor.State.FALLING || !loaded(at)) {
            return;
        }
        Compat.spawn(at.getWorld(), Compat.particle("flame"), at, 25, 0.7, 0.03, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("large_smoke"), at, 10, 0.6, 0.02, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle(m.type.trail), at, 10, 0.8, 0.02, m.type.color);
        Compat.spawn(at.getWorld(), Compat.particle("dust"), at, 10, 0.8, 0, m.type.color);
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
        double radius = plugin.getConfig().getDouble("impact.radius", 8);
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
                double force = 1 - distance / (radius + 1);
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
