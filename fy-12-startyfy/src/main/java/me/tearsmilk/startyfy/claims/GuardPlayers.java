package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.event.raid.RaidTriggerEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** What players do in claims of others, with their hands or from afar. */
final class GuardPlayers implements Listener {

    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST};

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;

    GuardPlayers(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- blocks

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        Block b = event.getBlock();
        if (!claims.ask(event, p, Flag.BUILD, b)) {
            event.setCancelled(true);
            return;
        }
        for (BlockFace f : SIDES) { // a torch, a door or sand of a neighbour would fall with it
            Block n = b.getRelative(f);
            Claim c = claims.at(n);
            if (c != null) {
                Material m = n.getType();
                boolean hangs = f == BlockFace.UP && m.hasGravity() || m != Material.AIR && !m.isSolid() && !n.isLiquid() || half(n, b);
                if (hangs && !claims.may(p, Flag.BUILD, n)) {
                    claims.refuse(event, p, c);
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    /** Two halves of one door, bed or tall plant. */
    private static boolean half(Block a, Block b) {
        BlockData d = a.getBlockData();
        return a.getType() == b.getType() && (d instanceof org.bukkit.block.data.type.Bed || d instanceof org.bukkit.block.data.type.Door);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        boolean ok = claims.ask(event, p, Flag.BUILD, event.getBlock());
        if (ok && event instanceof BlockMultiPlaceEvent) {
            for (BlockState s : ((BlockMultiPlaceEvent) event).getReplacedBlockStates()) {
                ok &= claims.ask(event, p, Flag.BUILD, s.getBlock());
            }
        }
        Block other = ok ? otherHalf(event.getBlock()) : null;
        if (!ok || other != null && !claims.ask(event, p, Flag.CHESTS, other)) {
            event.setCancelled(true);
            event.setBuild(false);
        }
    }

    /** The chest that makes a big one with this, or null. */
    static Block otherHalf(Block b) {
        BlockData d = b.getBlockData();
        if (!(d instanceof Chest) || ((Chest) d).getType() == Chest.Type.SINGLE) {
            return null;
        }
        int[] f = {((Chest) d).getFacing().getModX(), ((Chest) d).getFacing().getModZ()};
        int turn = ((Chest) d).getType() == Chest.Type.LEFT ? 1 : -1; // seen from the front the left half has its mate clockwise
        return b.getRelative(-f[1] * turn, 0, f[0] * turn);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        if (!claims.ask(event, event.getPlayer(), Flag.BUILD, event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        bucket(event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        bucket(event);
    }

    private void bucket(PlayerBucketEvent event) {
        if (!claims.ask(event, event.getPlayer(), Flag.BUILD, event.getBlock()) || !claims.ask(event, event.getPlayer(), Flag.BUILD, event.getBlockClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        Player p = event.getPlayer();
        if (b == null) {
            return;
        }
        Material m = b.getType();
        if (event.getAction() == Action.PHYSICAL) {
            Flag f = Touch.block(m);
            if (f != null && !claims.may(p, f, b)) {
                if (f == Flag.BUILD) {
                    claims.refuse(event, p, claims.at(b));
                }
                event.setCancelled(true);
            }
            return;
        }
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            Flag f = m == Material.DRAGON_EGG || m == Material.NOTE_BLOCK ? Flag.BUILD : null;
            if (f != null && !claims.ask(event, p, f, b)) {
                event.setCancelled(true);
            }
            return;
        }
        Flag f = Touch.block(m);
        Block mate = f == Flag.CHESTS ? otherHalf(b) : null;
        if (f != null && !claims.may(p, f, b) || mate != null && !claims.may(p, f, mate)) {
            claims.refuse(event, () -> event.useInteractedBlock() == Event.Result.DENY, p, claims.at(mate == null || !claims.may(p, f, b) ? b : mate));
            event.setUseInteractedBlock(Event.Result.DENY);
            if (f == Flag.BUILD || !Touch.harmless(event.getItem(), m)) {
                event.setUseItemInHand(Event.Result.DENY);
            }
            return;
        }
        ItemStack item = event.getItem();
        if (!Touch.harmless(item, m) && !(claims.may(p, Flag.BUILD, b) && claims.may(p, Flag.BUILD, b.getRelative(event.getBlockFace())))) {
            // against the wall of a claim one may build outside of it, the events of the block or the entity decide about that
            boolean outside = claims.may(p, Flag.BUILD, b.getRelative(event.getBlockFace()));
            if (!outside || !item.getType().isBlock()) {
                if (f == null) {
                    claims.refuse(event, () -> event.useItemInHand() == Event.Result.DENY, p, claims.at(claims.may(p, Flag.BUILD, b) ? b.getRelative(event.getBlockFace()) : b));
                }
                event.setUseItemInHand(Event.Result.DENY);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLectern(PlayerTakeLecternBookEvent event) {
        if (!claims.ask(event, event.getPlayer(), Flag.CHESTS, event.getLectern().getBlock())) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- entities

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent event) {
        entity(event, event.getPlayer(), event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityAt(PlayerInteractAtEntityEvent event) {
        entity(event, event.getPlayer(), event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        entity(event, event.getPlayer(), event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent event) {
        entity(event, event.getPlayer(), event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent event) {
        entity(event, event.getPlayer(), event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUnleash(PlayerUnleashEntityEvent event) {
        entity(event, event.getPlayer(), event.getEntity());
    }

    private void entity(Event event, Player p, Entity e) {
        Flag f = Touch.click(e, p);
        if (f != null && !claims.ask(event, p, f, e.getLocation())) {
            ((Cancellable) event).setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Entity e = event.getCaught();
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && e != null && (e instanceof Player
                ? !fight(event, event.getPlayer(), (Player) e) : !(e instanceof org.bukkit.entity.Item) && !mayHurt(event, event.getPlayer(), e))) {
            event.setCancelled(true);
            event.getHook().remove();
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPut(EntityPlaceEvent event) {
        Player p = event.getPlayer();
        Flag f = event.getEntity() instanceof org.bukkit.entity.Vehicle && !(event.getEntity() instanceof LivingEntity) ? Flag.VEHICLES : Flag.BUILD;
        if (p != null && !claims.ask(event, p, f, event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        if (event.getPlayer() != null && (!claims.ask(event, event.getPlayer(), Flag.BUILD, event.getEntity().getLocation()) || !claims.ask(event, event.getPlayer(), Flag.BUILD, event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUnhang(HangingBreakByEntityEvent event) {
        Entity by = event.getRemover();
        Player p = Touch.behind(by);
        Location at = event.getEntity().getLocation();
        if (p != null ? !claims.ask(event, p, Flag.BUILD, at) : !claims.may(null, by instanceof Creeper ? Flag.EXPLOSIONS : Flag.MOB_GRIEF, at)) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- fights

    private boolean mayHurt(Event event, Player p, Entity victim) {
        Flag f = Touch.hurt(victim, p);
        return f == null || claims.ask(event, p, f, victim.getLocation());
    }

    private boolean fight(Event event, Player a, Player b) {
        if (a == b) {
            return true;
        }
        // on Folia the other one may be in another region; his place is only read
        boolean ok = claims.may(null, Flag.PVP, b.getLocation()) && claims.may(null, Flag.PVP, a.getLocation()) || a.hasPermission(ClaimsModule.ADMIN) && claims.free(a);
        if (!ok) {
            claims.refusals.later(event, () -> Compat.actionBar(a, plugin.messages().line(a, "claims.no-pvp")));
        }
        return ok;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHurt(EntityDamageByEntityEvent event) {
        Entity victim = event.getEntity();
        Entity by = event.getDamager();
        Player p = Touch.behind(by);
        EntityDamageEvent.DamageCause cause = event.getCause();
        boolean blast = cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION;
        if (victim instanceof Player) {
            if (p != null ? !fight(event, p, (Player) victim) : blast && !Touch.enemy(by) && !claims.may(null, Flag.PVP, victim.getLocation())) {
                event.setCancelled(true);
            }
            return;
        }
        if (p != null) {
            if (!mayHurt(event, p, victim)) {
                event.setCancelled(true);
                if (by instanceof Projectile && !(by instanceof Trident)) {
                    by.remove(); // it would hit again and again
                }
            }
            return;
        }
        Location at = victim.getLocation();
        if (by instanceof Projectile && ((Projectile) by).getShooter() instanceof org.bukkit.projectiles.BlockProjectileSource && Touch.hurt(victim, null) != null) {
            Block from = ((org.bukkit.projectiles.BlockProjectileSource) ((Projectile) by).getShooter()).getBlock();
            if (!reach(from, at)) {
                event.setCancelled(true);
            }
        } else if (Touch.thing(victim) && !blast && !claims.may(null, Flag.MOB_GRIEF, at)) {
            event.setCancelled(true);
        }
    }

    private boolean reach(Block from, Location to) {
        return claims.index().mayReach(from.getWorld().getName(), from.getX(), from.getY(), from.getZ(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
    }

    /** Explosions hurt nothing where they may not break blocks; players and monsters look after themselves. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlast(EntityDamageEvent event) {
        EntityDamageEvent.DamageCause c = event.getCause();
        if (c != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION && c != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            return;
        }
        Entity e = event.getEntity();
        if (e instanceof Player) {
            if (c == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION && !claims.may(null, Flag.PVP, e.getLocation())) {
                event.setCancelled(true);
            }
        } else if (Touch.hurt(e, null) != null && !claims.may(null, Flag.EXPLOSIONS, e.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCombust(EntityCombustByEntityEvent event) {
        Player p = Touch.behind(event.getCombuster());
        Entity e = event.getEntity();
        if (p != null && (e instanceof Player ? !fight(event, p, (Player) e) : !mayHurt(event, p, e))) {
            event.setCancelled(true);
        }
    }

    private boolean affect(Player p, LivingEntity e) {
        return e == p || (e instanceof Player ? claims.may(null, Flag.PVP, e.getLocation()) && claims.may(null, Flag.PVP, p.getLocation())
                : Touch.hurt(e, p) == null || claims.may(p, Touch.hurt(e, p), e.getLocation()));
    }

    /** Good potions for others are stopped too: which ones are good differs from version to version. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        Player p = Touch.behind(event.getEntity());
        if (p != null) {
            for (LivingEntity e : event.getAffectedEntities()) {
                if (!affect(p, e)) {
                    event.setIntensity(e, 0);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent event) {
        AreaEffectCloud cloud = event.getEntity();
        Player p = Touch.behind(cloud);
        if (p != null) {
            event.getAffectedEntities().removeIf(e -> !affect(p, e));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLightning(LightningStrikeEvent event) {
        LightningStrike bolt = event.getLightning();
        if (event.getCause() != LightningStrikeEvent.Cause.TRIDENT || claims.at(bolt.getLocation()) == null) {
            return;
        }
        for (Entity e : bolt.getWorld().getNearbyEntities(bolt.getLocation(), 4, 4, 4, x -> x instanceof Trident)) {
            Player p = Touch.behind(e);
            if (p != null && !claims.may(p, Flag.ANIMALS, bolt.getLocation())) {
                event.setCancelled(true);
            }
        }
    }

    /** Arrows that break chorus flowers and pots; before 1.17 this event cannot be stopped, the block event does it there. */
    @EventHandler(priority = EventPriority.LOW)
    public void onHit(ProjectileHitEvent event) {
        Block b = event.getHitBlock();
        Player p = b == null ? null : Touch.behind(event.getEntity());
        if (p == null || !(event instanceof Cancellable)) {
            return;
        }
        String n = b.getType().name();
        if ((n.equals("CHORUS_FLOWER") || n.equals("DECORATED_POT") || n.equals("POINTED_DRIPSTONE")) && !claims.ask(event, p, Flag.BUILD, b)) {
            ((Cancellable) event).setCancelled(true);
            event.getEntity().remove();
        }
    }

    /** With wheat in the hand one could lead the cows of a neighbour home. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTempt(EntityTargetEvent event) {
        if (event.getReason() == EntityTargetEvent.TargetReason.TEMPT && event.getTarget() instanceof Player && !mayTempt((Player) event.getTarget(), event.getEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean mayTempt(Player p, Entity e) {
        Flag f = Touch.hurt(e, p);
        return f == null || claims.may(p, f, e.getLocation());
    }

    // ---------------------------------------------------------------- boats, carts, raids, items

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleHurt(VehicleDamageEvent event) {
        vehicle(event, event.getAttacker(), event.getVehicle());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleBreak(VehicleDestroyEvent event) {
        vehicle(event, event.getAttacker(), event.getVehicle());
    }

    private void vehicle(Event event, Entity by, Entity vehicle) {
        Player p = Touch.behind(by);
        if (p != null ? !claims.ask(event, p, Flag.VEHICLES, vehicle.getLocation())
                : by != null && !claims.may(null, by instanceof org.bukkit.entity.Explosive ? Flag.EXPLOSIONS : Flag.MOB_GRIEF, vehicle.getLocation())) {
            ((Cancellable) event).setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEnter(VehicleEnterEvent event) {
        Entity e = event.getEntered();
        Entity v = event.getVehicle();
        if (e instanceof Player) {
            Flag f = v instanceof LivingEntity ? Touch.click(v, (Player) e) : Flag.VEHICLES;
            if (f != null && !claims.ask(event, (Player) e, f, v.getLocation())) {
                event.setCancelled(true);
            }
            return;
        }
        // a boat from outside must not carry the villagers away
        if (Touch.hurt(e, null) == null || claims.at(e.getLocation()) == null) {
            return;
        }
        Location home = Origin.of(plugin, v);
        boolean ok = home == null || claims.index().mayReach(v.getWorld().getName(), home.getBlockX(), home.getBlockY(), home.getBlockZ(),
                e.getLocation().getBlockX(), e.getLocation().getBlockY(), e.getLocation().getBlockZ());
        List<Entity> on = v.getPassengers();
        for (Entity o : on) {
            ok |= o instanceof Player && claims.may((Player) o, Flag.ANIMALS, e.getLocation());
        }
        for (Entity o : on) {
            ok &= !(o instanceof Player) || claims.may((Player) o, Flag.ANIMALS, e.getLocation());
        }
        if (!ok) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onRaid(RaidTriggerEvent event) {
        if (!claims.may(event.getPlayer(), Flag.ANIMALS, event.getPlayer().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player && !claims.may((Player) event.getEntity(), Flag.PICKUP, event.getItem().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player && event.getFoodLevel() < ((Player) event.getEntity()).getFoodLevel()
                && !claims.may(null, Flag.HUNGER, event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }
}
