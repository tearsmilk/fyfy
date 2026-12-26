package me.tearsmilk.bossfy.arena;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.util.Compat;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Nobody stays inside blocks the plugin has just put, and nobody is hurt because of them. */
public final class Footing implements Listener {

    private static final long SAFE = 5000;
    private static final int REACH = 8;
    private static final int UP = 24;
    private static final int DOWN = 4;
    /** Edges touch without being inside each other. */
    private static final double EDGE = 0.02;
    /** As high as one steps without a jump: feet may be that deep in the box of a stair. */
    private static final double STEP = 0.6;

    private final BossFyPlugin plugin;
    private final NamespacedKey place;
    /** Moved or joined a moment ago: no damage from falling or from blocks until then. */
    private final Map<UUID, Long> safe = new ConcurrentHashMap<>();
    /** A teleport may take a tick or two. */
    private final Map<UUID, Long> sent = new ConcurrentHashMap<>();

    public Footing(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.place = new NamespacedKey(plugin, "place");
    }

    // ---------------------------------------------------------------- who is inside a block

    /** On the thread that owns the area. @param hot lava and fire count as blocks too */
    public void free(World w, BoundingBox area, boolean hot) {
        for (LivingEntity e : bodies(w, area)) {
            free(e, hot);
        }
    }

    /** Everybody there who is not ours. */
    List<LivingEntity> bodies(World w, BoundingBox area) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : w.getNearbyEntities(area)) {
            if (e instanceof LivingEntity && !(e instanceof ArmorStand) && plugin.sched().owns(e) && !e.isDead()
                    && !(e instanceof Player && ((Player) e).getGameMode() == GameMode.SPECTATOR) && !e.hasMetadata("NPC")
                    && plugin.entities().fight(e) == null && !e.getPersistentDataContainer().has(place, PersistentDataType.STRING)) {
                out.add((LivingEntity) e);
            }
        }
        return out;
    }

    private void free(LivingEntity e, boolean hot) {
        long now = System.currentTimeMillis();
        Long last = sent.get(e.getUniqueId());
        if (last != null && now - last < 150 || !blocked(e.getWorld(), e.getBoundingBox(), hot)) {
            return;
        }
        Location to = spot(e);
        if (to == null) {
            return;
        }
        sent.values().removeIf(t -> now - t > SAFE);
        sent.put(e.getUniqueId(), now);
        protect(e);
        e.setFallDistance(0);
        if (hot) {
            e.setFireTicks(0);
        }
        e.leaveVehicle();
        e.eject();
        Compat.teleport(e, to);
    }

    private void protect(Entity e) {
        long now = System.currentTimeMillis();
        safe.values().removeIf(t -> t < now);
        safe.put(e.getUniqueId(), now + SAFE);
    }

    /** The whole width of the body counts, not only its middle. */
    private static boolean blocked(World w, BoundingBox body, boolean hot) {
        BoundingBox all = body.clone().expand(-EDGE);
        BoundingBox upper = body.getHeight() > STEP + 0.1 ? new BoundingBox(all.getMinX(), body.getMinY() + STEP, all.getMinZ(), all.getMaxX(), all.getMaxY(), all.getMaxZ()) : all;
        for (int x = floor(all.getMinX()); x <= floor(all.getMaxX()); x++) {
            for (int z = floor(all.getMinZ()); z <= floor(all.getMaxZ()); z++) {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = floor(all.getMinY()); y <= floor(all.getMaxY()); y++) {
                    Block b = w.getBlockAt(x, y, z);
                    Material m = b.getType();
                    if (hot && hot(m) || m.isOccluding() || !b.isPassable() && b.getBoundingBox().overlaps(upper)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hot(Material m) {
        return m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE;
    }

    private static int floor(double d) {
        return (int) Math.floor(d);
    }

    /** The nearest free ground, rather under the open sky than in a cave; without any, the first free place above. */
    private Location spot(LivingEntity e) {
        Location at = e.getLocation();
        World w = at.getWorld();
        double half = e.getWidth() / 2;
        double height = e instanceof Player ? 1.8 : e.getHeight();
        double best = Double.MAX_VALUE;
        Location to = null;
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                Location c = new Location(w, at.getBlockX() + dx + 0.5, at.getBlockY(), at.getBlockZ() + dz + 0.5, at.getYaw(), at.getPitch());
                double side = (c.getX() - at.getX()) * (c.getX() - at.getX()) + (c.getZ() - at.getZ()) * (c.getZ() - at.getZ());
                if (side >= best || !w.isChunkLoaded(c.getBlockX() >> 4, c.getBlockZ() >> 4) || !plugin.sched().owns(c)) {
                    continue;
                }
                int sky = w.getHighestBlockYAt(c.getBlockX(), c.getBlockZ());
                for (int dy = -DOWN; dy <= UP; dy++) {
                    int y = at.getBlockY() + dy;
                    double cost = side + dy * dy + (y > sky ? 0 : 400);
                    if (cost < best && ground(w.getBlockAt(c.getBlockX(), y - 1, c.getBlockZ())) && !blocked(w, body(c, y, half, height), true)) {
                        best = cost;
                        to = c.clone();
                        to.setY(y);
                    }
                }
            }
        }
        for (int y = at.getBlockY() + 1; to == null && y < w.getMaxHeight(); y++) {
            Location c = new Location(w, at.getBlockX() + 0.5, y, at.getBlockZ() + 0.5, at.getYaw(), at.getPitch());
            if (!blocked(w, body(c, y, half, height), true)) {
                to = c;
            }
        }
        return to;
    }

    private static BoundingBox body(Location c, int y, double half, double height) {
        return new BoundingBox(c.getX() - half, y, c.getZ() - half, c.getX() + half, y + height, c.getZ() + half);
    }

    private static boolean ground(Block b) {
        return b.getType().isOccluding() && b.getType() != Material.MAGMA_BLOCK;
    }

    // ---------------------------------------------------------------- damage and joining

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        boolean heat = false;
        switch (event.getCause()) {
            case LAVA:
            case FIRE:
            case FIRE_TICK:
                heat = true;
                break;
            case FALL:
            case SUFFOCATION:
                break;
            default:
                return;
        }
        Long until = safe.get(event.getEntity().getUniqueId());
        if (!heat && until != null && System.currentTimeMillis() < until || plugin.builder().moving(event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    /** Somebody who left the server here may find other blocks around him than when he left. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (plugin.builder().changed(p.getLocation(), p.getLastPlayed())) {
            protect(p);
            for (long delay : new long[] {1, 10, 40}) {
                plugin.sched().entityLater(p, () -> {
                    if (p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR) {
                        free(p, true);
                    }
                }, delay);
            }
        }
    }
}
