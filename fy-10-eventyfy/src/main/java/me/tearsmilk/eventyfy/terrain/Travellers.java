package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Ground;
import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Mark;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Snow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players who leave the game on a mountain come back to a place where it stands no more, or where it stands now.
 * Everybody near it carries a mark in the own player data, which the server saves together with the position, so this
 * works after a crash too.
 */
final class Travellers implements Listener {

    private final EventyFyPlugin plugin;
    private final Mountains owner;
    private final Mark key;
    private final Set<UUID> arriving = ConcurrentHashMap.newKeySet();

    Travellers(EventyFyPlugin plugin, Mountains owner) {
        this.plugin = plugin;
        this.owner = owner;
        this.key = new Mark(plugin, "on-mountain");
    }

    /** Region thread of the mountain, every second. */
    void mark(Mountain m) {
        for (Entity e : m.visitors()) {
            if (e instanceof Player && !arriving.contains(e.getUniqueId())) {
                boolean marked = key.has(e.getPersistentDataContainer(), PersistentDataType.STRING);
                if (m.contains(e.getLocation())) {
                    if (!marked) {
                        key.set(e.getPersistentDataContainer(), PersistentDataType.STRING, m.land.id);
                    }
                } else if (marked) {
                    key.remove(e.getPersistentDataContainer());
                }
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (key.has(p.getPersistentDataContainer(), PersistentDataType.STRING) || owner.at(p.getLocation()) != null) {
            arriving.add(p.getUniqueId());
            settle(p, 0);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        arriving.remove(event.getPlayer().getUniqueId());
    }

    private void settle(Player p, int tries) {
        plugin.sched().entityLater(p, () -> {
            if (!p.isOnline() || !arriving.contains(p.getUniqueId())) {
                return;
            }
            Location at = p.getLocation();
            if (tries < 100 && (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4) || owner.waits(at))) {
                p.setFallDistance(0);
                settle(p, tries + 1); // the land is being put back right now
                return;
            }
            Mountain m = owner.at(at);
            boolean mountain = m != null;
            Location to = p.isDead() || p.getGameMode() == GameMode.SPECTATOR ? null
                    : mountain || p.isFlying() || p.isGliding() ? buried(at, p) || pinched(p) ? above(pinched(p) ? middle(at) : at) : null : safe(at, p);
            p.setFallDistance(0);
            if (to != null) {
                to = mountain ? m.settle(to) : to;
                p.leaveVehicle();
                Compat.teleport(p, to);
            }
            if (!mountain) {
                key.remove(p.getPersistentDataContainer());
            }
            plugin.sched().entityLater(p, () -> arriving.remove(p.getUniqueId()), 60L);
        }, 1L);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.FALL && cause != EntityDamageEvent.DamageCause.SUFFOCATION) {
            return;
        }
        Entity e = event.getEntity();
        if (arriving.contains(e.getUniqueId()) || owner.moving(e.getLocation())) {
            event.setCancelled(true);
        }
    }

    /** Standing on a slab, a carpet or farmland puts the feet inside a block. */
    static boolean onSlab(Location at) {
        BlockData data = at.getBlock().getBlockData();
        double top = data instanceof Snow ? (((Snow) data).getLayers() - 1) / 8.0 // one sinks into the upper layer
                : at.getBlock().getBoundingBox().getHeight();
        return at.getY() - Math.floor(at.getY()) >= top - 0.01;
    }

    private static boolean buried(Location at, Entity e) {
        return !at.getBlock().isPassable() && !onSlab(at)
                || e instanceof LivingEntity && !((LivingEntity) e).getEyeLocation().getBlock().isPassable();
    }

    /** A shoulder is inside the next column: the server counts that as being buried, although the middle of the body is free. */
    static boolean pinched(Entity e) {
        if (!(e instanceof LivingEntity) || e.getWidth() > 1) {
            return false;
        }
        Location at = e.getLocation();
        for (int[] c : columns(at.getX(), at.getZ(), e.getWidth())) {
            for (double y : new double[]{0.1, ((LivingEntity) e).getEyeHeight()}) {
                if (at.getWorld().getBlockAt(c[0], (int) Math.floor(at.getY() + y), c[1]).getType().isOccluding()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Columns of blocks {x, z} under the corners of a body, as wide as the server looks: who only touches a wall is not in it. */
    static int[][] columns(double x, double z, double width) {
        double w = width * 0.4;
        int[][] all = new int[4][];
        for (int i = 0; i < 4; i++) {
            all[i] = new int[]{(int) Math.floor((i & 1) == 0 ? x - w : x + w), (int) Math.floor((i & 2) == 0 ? z - w : z + w)};
        }
        return all;
    }

    /** The same block, its middle: a body fits there. */
    static Location middle(Location at) {
        Location to = at.clone();
        to.setX(at.getBlockX() + 0.5);
        to.setZ(at.getBlockZ() + 0.5);
        return to;
    }

    private static boolean room(Block feet) {
        Block head = feet.getRelative(0, 1, 0);
        return feet.isPassable() && head.isPassable() && feet.getType() != Material.LAVA && head.getType() != Material.LAVA;
    }

    private static Location above(Location at) {
        World w = at.getWorld();
        for (int y = at.getBlockY(); y < w.getMaxHeight() - 1; y++) {
            if (room(w.getBlockAt(at.getBlockX(), y, at.getBlockZ()))) {
                Location to = at.clone();
                to.setY(y);
                return to;
            }
        }
        return null;
    }

    /** Where to put somebody who is inside a block or high in the air; null when the place is fine. */
    static Location safe(Location at, Entity e) {
        if (buried(at, e) || pinched(e)) {
            return above(pinched(e) ? middle(at) : at);
        }
        World w = at.getWorld();
        int low = Ground.minHeight(w);
        for (int y = Math.min(at.getBlockY(), w.getMaxHeight() - 1); y >= low; y--) {
            Block b = w.getBlockAt(at.getBlockX(), y, at.getBlockZ());
            if (!b.isPassable() || b.isLiquid()) {
                if (at.getY() - y <= 3.5) {
                    return null;
                }
                Location to = at.clone();
                to.setY(y + 1);
                return to;
            }
        }
        return null;
    }
}
