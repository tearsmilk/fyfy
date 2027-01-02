package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Ranges;
import org.bukkit.Location;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.projectiles.ProjectileSource;

/** Keeps falling things harmless for the world and impossible to farm, and reports kills in the rain. */
public final class DropListener implements Listener {

    private final RainFyPlugin plugin;
    private final DropEngine drops;

    public DropListener(RainFyPlugin plugin) {
        this.plugin = plugin;
        this.drops = plugin.drops();
    }

    /** Where a falling egg broke last, per thread. */
    private final ThreadLocal<Location> broken = new ThreadLocal<>();

    // ------------------------------------------------------------------ items

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!drops.ours(e.getItem())) {
            return;
        }
        Drop d = drops.of(e.getItem());
        if (d == null || !d.type.keep || !(e.getEntity() instanceof Player)) {
            e.setCancelled(true);
        } else if (e.getRemaining() > 0 ? !drops.mayTake(d, (Player) e.getEntity()) : !drops.take(d, (Player) e.getEntity())) {
            // a part of the stack does not count, but neither may it get around the limit
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHopper(InventoryPickupItemEvent e) {
        cancelOurs(e, e.getItem());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMerge(ItemMergeEvent e) {
        if (drops.ours(e.getEntity()) || drops.ours(e.getTarget())) {
            e.setCancelled(true);
        }
    }

    /** A coin can only get into an inventory through another plugin; it vanishes as soon as it is touched. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (drops.ours(e.getCurrentItem())) {
            e.setCancelled(true);
            e.setCurrentItem(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (drops.ours(e.getItemDrop().getItemStack())) {
            e.getItemDrop().remove();
        }
    }

    // ------------------------------------------------------------------ projectiles and blocks

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHit(ProjectileHitEvent e) {
        Drop d = drops.of(e.getEntity());
        if (e.getEntity() instanceof Egg) {
            broken.set(drops.ours(e.getEntity()) ? e.getEntity().getLocation() : null);
        }
        if (d == null || e.getHitEntity() instanceof Player && drops.canStrike(d, (Player) e.getHitEntity())) {
            return; // a player is dealt with when the damage comes
        }
        d.at = e.getEntity().getLocation();
        drops.land(d);
        if (!(e.getEntity() instanceof AbstractArrow)) { // arrows stay in the ground until their lifetime ends
            d.remove();
        }
    }

    /** Falling bottles break and shine, but orbs would be free for everybody. The action "xp" gives experience. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBottle(ExpBottleEvent e) {
        if (drops.ours(e.getEntity())) {
            e.setExperience(0);
        }
    }

    /** A chicken from a falling egg appears right after the hit, on the same thread, and would stay for ever. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHatch(CreatureSpawnEvent e) {
        Location at = broken.get();
        if (at != null && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.EGG && at.getWorld() == e.getLocation().getWorld()
                && at.distanceSquared(e.getLocation()) < 1) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamageBy(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Projectile) || !drops.ours(e.getDamager())) {
            return;
        }
        Drop d = drops.of(e.getDamager());
        if (e.isCancelled() || d == null || !(e.getEntity() instanceof Player) || !drops.canStrike(d, (Player) e.getEntity())) {
            e.setCancelled(true);
            return;
        }
        Player p = (Player) e.getEntity();
        double damage = Ranges.roll(d.type.damage, 0);
        e.setDamage(damage);
        d.at = d.entity.getLocation();
        if (damage > 0 && e.getFinalDamage() <= 0) { // stopped by a shield
            drops.land(d);
            d.remove();
            return;
        }
        RainContext ctx = new RainContext(d.rain, Trigger.ON_DROP_HIT_PLAYER).player(p).drop(d).at(d.at);
        if (!plugin.dispatcher().event(ctx)) {
            e.setCancelled(true);
        } else {
            drops.finish(d, ctx.value(d.value), d.type.onHit);
        }
        d.remove();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLand(EntityChangeBlockEvent e) {
        if (!drops.ours(e.getEntity())) {
            return;
        }
        e.setCancelled(true); // neither a fallen block nor an enderman changes the world
        Drop d = drops.of(e.getEntity());
        if (d != null && d.type.kind == DropType.Kind.BLOCK) {
            d.at = e.getEntity().getLocation();
            drops.land(d);
            d.remove();
        }
    }

    /** Snow golems leave snow behind them. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTrail(EntityBlockFormEvent e) {
        cancelOurs(e, e.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPrime(ExplosionPrimeEvent e) {
        if (e.getEntity() instanceof Projectile) {
            cancelOurs(e, e.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(EntityExplodeEvent e) {
        if (oursOrShotByOurs(e.getEntity())) {
            e.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getIgnitingEntity() != null && oursOrShotByOurs(e.getIgnitingEntity())) {
            e.setCancelled(true);
        }
    }

    private boolean oursOrShotByOurs(Entity e) {
        ProjectileSource by = e instanceof Projectile ? ((Projectile) e).getShooter() : null;
        return drops.ours(e) || by instanceof Entity && drops.ours((Entity) by);
    }

    // ------------------------------------------------------------------ mobs

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        Drop d = e.getCause() == EntityDamageEvent.DamageCause.FALL ? drops.of(e.getEntity()) : null;
        if (d != null && !d.type.options.bool("fall-damage", false)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSun(EntityCombustEvent e) {
        if (e instanceof EntityCombustByEntityEvent) {
            if (((EntityCombustByEntityEvent) e).getCombuster() instanceof Projectile) {
                cancelOurs(e, ((EntityCombustByEntityEvent) e).getCombuster());
            }
            return;
        }
        Drop d = e instanceof EntityCombustByBlockEvent ? null : drops.of(e.getEntity());
        if (d != null && !d.type.options.bool("burn", false)) {
            e.setCancelled(true);
        }
    }

    /** No shearing, milking, taming, leads, name tags or buckets. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEntityEvent e) {
        Drop d = drops.of(e.getRightClicked());
        if (d == null ? drops.ours(e.getRightClicked()) : !d.type.options.bool("interact", false)) {
            e.setCancelled(true);
        }
    }

    /** Not covered by the event above. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        onUse(e);
    }

    /** No zombie to drowned, no slime splitting: the new mobs would not be watched. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTransform(EntityTransformEvent e) {
        cancelOurs(e, e.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(EntityPortalEvent e) {
        cancelOurs(e, e.getEntity());
    }

    /** Chicken eggs and the like. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLay(EntityDropItemEvent e) {
        cancelOurs(e, e.getEntity());
    }

    private void cancelOurs(Cancellable e, Entity entity) {
        if (drops.ours(entity)) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ kills

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLoot(EntityDeathEvent e) {
        if (!(e.getEntity() instanceof Player) && drops.ours(e.getEntity())) {
            Drop d = drops.of(e.getEntity());
            if (d == null || !d.type.options.bool("loot", false)) {
                e.getDrops().clear();
            }
            if (d == null || !d.type.options.bool("xp", false)) {
                e.setDroppedExp(0);
            }
        }
    }

    /** On Paper another plugin may cancel a death: then the mob lives on and is still ours to remove. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        Drop d = drops.of(e.getEntity());
        if (e.getEntity() instanceof Player) {
            Player dead = (Player) e.getEntity();
            ActiveRain r = plugin.tracker().rainOf(dead);
            if (r != null && r.running()) {
                plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_PLAYER_DEATH).player(dead).entity(killer).at(dead.getLocation())
                        .var("killer", killer == null ? "" : killer.getName()));
            }
        }
        if (killer != null && killer != e.getEntity()) {
            ActiveRain r = plugin.tracker().rainOf(killer);
            boolean player = e.getEntity() instanceof Player;
            if (r != null && r.running()) {
                RainContext ctx = new RainContext(r, player ? Trigger.ON_PLAYER_KILL : Trigger.ON_MOB_KILL).player(killer)
                        .entity(e.getEntity()).at(e.getEntity().getLocation())
                        .var(player ? "victim" : "mob", player || e.getEntity().getCustomName() != null ? e.getEntity().getName()
                                : e.getEntity().getType().name().toLowerCase(java.util.Locale.ROOT));
                if (d != null) {
                    ctx.drop(d);
                    r.addScore(killer.getUniqueId(), d.type.score);
                }
                plugin.sched().run(killer, () -> plugin.dispatcher().fire(r, ctx));
            }
        }
        if (d != null) {
            drops.forget(d); // the body falls by itself
        }
    }
}
