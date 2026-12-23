package me.tearsmilk.bossfy.listener;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.fight.Entities;
import me.tearsmilk.bossfy.fight.Fight;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntitySpellCastEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.entity.SlimeSplitEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Keeps bosses and everything of a fight as the plugin made them: no leash, no boat, no renaming, no
 * healing, no changing of blocks or shape, no drops; and removes what a crash has left.
 */
public final class BodyListener implements Listener {

    private final BossFyPlugin plugin;

    public BodyListener(BossFyPlugin plugin) {
        this.plugin = plugin;
        mounts("org.bukkit.event.entity.EntityMountEvent", "org.spigotmc.event.entity.EntityMountEvent");
        loads();
    }

    private boolean ours(Entity e) {
        return e != null && plugin.entities().fight(e) != null;
    }

    private boolean boss(Entity e) {
        return e != null && plugin.entities().role(e) == Entities.Role.BOSS;
    }

    private void refuse(Cancellable event, Entity e) {
        if (ours(e)) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- what players try

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent event) {
        refuse(event, event.getRightClicked()); // name tags, leads, buckets, shears, trading, saddles
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractAtEntityEvent event) {
        refuse(event, event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLeash(PlayerLeashEntityEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicle(VehicleEnterEvent event) {
        refuse(event, event.getEntered());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRod(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY) {
            refuse(event, event.getCaught());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEffect(EntityPotionEffectEvent event) {
        if (boss(event.getEntity()) && event.getCause() != EntityPotionEffectEvent.Cause.PLUGIN && event.getNewEffect() != null) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- what the mob itself tries

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHeal(EntityRegainHealthEvent event) {
        if (boss(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTarget(EntityTargetEvent event) {
        if (ours(event.getEntity()) && event.getTarget() != null) {
            Fight f = plugin.fights().of(event.getEntity());
            if (f == null || !(event.getTarget() instanceof Player) || !f.canTarget((Player) event.getTarget())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTeleport(EntityTeleportEvent event) {
        if (ours(event.getEntity())) {
            Fight f = plugin.fights().of(event.getEntity());
            if (f != null && !f.arena.contains(event.getTo())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPortal(EntityPortalEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onShoot(ProjectileLaunchEvent event) {
        Projectile shot = event.getEntity();
        if (shot.getShooter() instanceof Entity && boss((Entity) shot.getShooter())) {
            quiet(event, (Entity) shot.getShooter());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBow(EntityShootBowEvent event) {
        quiet(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSpell(EntitySpellCastEvent event) {
        quiet(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrime(ExplosionPrimeEvent event) {
        quiet(event, event.getEntity());
    }

    /** The own attacks of the mob are off unless "attack: {vanilla: true}". */
    private void quiet(Cancellable event, Entity boss) {
        if (boss(boss)) {
            Fight f = plugin.fights().of(boss);
            if (f == null || !f.active() || !f.type.vanillaAttacks) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChange(EntityChangeBlockEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onExplode(EntityExplodeEvent event) {
        Entity e = event.getEntity();
        if (ours(e) || e instanceof Projectile && ((Projectile) e).getShooter() instanceof Entity && ours((Entity) ((Projectile) e).getShooter())) {
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTransform(EntityTransformEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSplit(SlimeSplitEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSun(EntityCombustEvent event) {
        if (boss(event.getEntity()) || event.getClass() == EntityCombustEvent.class) { // guards burn from players, not from the sun
            refuse(event, event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPickup(EntityPickupItemEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrop(EntityDropItemEvent event) {
        refuse(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(EntityDeathEvent event) {
        if (ours(event.getEntity())) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    // ---------------------------------------------------------------- the arena

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(EntitySpawnEvent event) {
        if (plugin.entities().spawning()) {
            if (event.isCancelled() && plugin.getConfig().getBoolean("protection.override-other-plugins.spawn")) {
                event.setCancelled(false);
            }
        } else if (event instanceof CreatureSpawnEvent && !plugin.getConfig().getBoolean("protection.natural-mobs")) {
            switch (((CreatureSpawnEvent) event).getSpawnReason()) {
                case CUSTOM:
                case DEFAULT:
                case SPAWNER_EGG:
                    return;
                default:
                    if (plugin.arenas().at(event.getLocation()) != null) {
                        event.setCancelled(true);
                    }
            }
        }
    }

    /** The death message takes the name of the killer as it is right after this event. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLastHit(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player && event.getFinalDamage() >= ((Player) event.getEntity()).getHealth()) {
            Fight f = plugin.fights().with((Player) event.getEntity());
            if (f != null) {
                f.body().plainName();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Arena a = plugin.arenas().at(event.getEntity().getLocation());
        if (a != null && plugin.fights().in(a.id) != null && plugin.getConfig().getBoolean("arena.keep-inventory")) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    // ---------------------------------------------------------------- leftovers

    /** Something of ours whose fight is gone. */
    private void sweep(Entity[] entities) {
        for (Entity e : entities) {
            if (ours(e) && plugin.fights().of(e) == null) {
                e.remove();
            }
        }
    }

    /** Chunks that were loaded before the plugin. */
    public void sweepLoaded() {
        for (World w : Bukkit.getWorlds()) {
            for (Chunk c : w.getLoadedChunks()) {
                plugin.sched().regionLater(new org.bukkit.Location(w, (c.getX() << 4) + 8, 64, (c.getZ() << 4) + 8), () -> {
                    if (w.isChunkLoaded(c.getX(), c.getZ())) {
                        sweep(w.getChunkAt(c.getX(), c.getZ()).getEntities());
                    }
                }, 1L);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorld(WorldUnloadEvent event) {
        plugin.fights().unload(event.getWorld());
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent event) {
        sweep(event.getChunk().getEntities());
    }

    /** Since 1.17 entities come later than their chunk, with an event of their own. */
    private void loads() {
        listen("org.bukkit.event.world.EntitiesLoadEvent", event -> {
            try {
                Collection<?> all = (Collection<?>) event.getClass().getMethod("getEntities").invoke(event);
                sweep(all.toArray(new Entity[0]));
            } catch (ReflectiveOperationException e) {
                plugin.trouble("EntitiesLoadEvent", e);
            }
        });
    }

    /** The event about riding was moved to another package in 1.20. */
    private void mounts(String... names) {
        for (String name : names) {
            if (listen(name, event -> {
                try {
                    Method mount = event.getClass().getMethod("getMount");
                    Entity rider = ((org.bukkit.event.entity.EntityEvent) event).getEntity();
                    Entity under = (Entity) mount.invoke(event);
                    String a = plugin.entities().fight(rider);
                    String b = plugin.entities().fight(under);
                    if (a != null && !a.equals(b) || b != null && !b.equals(a)) {
                        ((Cancellable) event).setCancelled(true);
                    }
                } catch (ReflectiveOperationException e) {
                    plugin.trouble("EntityMountEvent", e);
                }
            })) {
                return;
            }
        }
    }

    private boolean listen(String name, java.util.function.Consumer<Event> code) {
        try {
            Class<? extends Event> type = Class.forName(name).asSubclass(Event.class);
            type.getMethod("getHandlerList").invoke(null);
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.HIGH, (l, event) -> {
                if (type.isInstance(event)) {
                    code.accept(event);
                }
            }, plugin);
            return true;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
