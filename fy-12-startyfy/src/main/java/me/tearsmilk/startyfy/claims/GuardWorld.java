package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Villager;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.List;

/** What the world does to claims by itself or with the help of a machine at the border. */
final class GuardWorld implements Listener {

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;

    GuardWorld(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    private boolean reach(Block from, Block to) {
        return claims.index().mayReach(to.getWorld().getName(), from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
    }

    private boolean reach(Location from, Location to) {
        return claims.index().mayReach(to.getWorld().getName(), from.getBlockX(), from.getBlockY(), from.getBlockZ(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
    }

    // ---------------------------------------------------------------- pistons and liquids

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent event) {
        BlockFace way = facing(event.getBlock(), event.getDirection());
        if (!reach(event.getBlock(), event.getBlock().getRelative(way)) || !move(event.getBlock(), event.getBlocks(), way)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent event) {
        if (!event.getBlocks().isEmpty() && !move(event.getBlock(), event.getBlocks(), facing(event.getBlock(), event.getDirection()).getOppositeFace())) {
            event.setCancelled(true);
        }
    }

    private static BlockFace facing(Block piston, BlockFace def) {
        BlockData d = piston.getBlockData();
        return d instanceof Directional ? ((Directional) d).getFacing() : def;
    }

    private boolean move(Block piston, List<Block> blocks, BlockFace way) {
        for (Block b : blocks) {
            if (claims.blocks.is(b) || !reach(piston, b) || !reach(piston, b.getRelative(way))) {
                return false;
            }
        }
        return true;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (!reach(event.getBlock(), event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- dispensers and hoppers

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        dispense(event, event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDress(BlockDispenseArmorEvent event) {
        dispense(event, event.getBlock());
    }

    private void dispense(Cancellable event, Block b) {
        BlockData d = b.getBlockData();
        if (d instanceof Directional && !reach(b, b.getRelative(((Directional) d).getFacing()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        Location from = event.getSource().getLocation();
        Location to = event.getDestination().getLocation();
        if (from == null || to == null || claims.at(from) == null && claims.at(to) == null && !(event.getSource() instanceof DoubleChestInventory)
                && !(event.getDestination() instanceof DoubleChestInventory)) {
            return; // most hoppers stand in no claim
        }
        Location hopper = event.getInitiator().getLocation();
        if (hopper == null) {
            return;
        }
        if (hopper.getX() != hopper.getBlockX()) { // a cart: it counts as standing where it was put, else it could fetch things
            InventoryHolder h = event.getInitiator().getHolder();
            Location home = h instanceof Entity ? Origin.of(plugin, (Entity) h) : null;
            hopper = home == null ? hopper : home;
        }
        if (!reach(hopper, event.getSource()) || !reach(hopper, event.getDestination())) {
            event.setCancelled(true);
        }
    }

    private boolean reach(Location hopper, Inventory other) {
        if (other instanceof DoubleChestInventory) {
            Location a = ((DoubleChestInventory) other).getLeftSide().getLocation();
            Location b = ((DoubleChestInventory) other).getRightSide().getLocation();
            return (a == null || reach(hopper, a)) && (b == null || reach(hopper, b));
        }
        return reach(hopper, other.getLocation());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSuck(InventoryPickupItemEvent event) {
        Location hopper = event.getInventory().getLocation();
        if (hopper != null && claims.at(event.getItem().getLocation()) != null && !reach(hopper, event.getItem().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onCart(VehicleCreateEvent event) {
        Entity v = event.getVehicle();
        if (!(v instanceof org.bukkit.entity.LivingEntity) && Origin.of(plugin, v) == null) {
            Location l = v.getLocation();
            Origin.set(plugin, v, l.getBlockX(), l.getBlockY(), l.getBlockZ());
        }
    }

    // ---------------------------------------------------------------- explosions and mobs

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (claims.raid(PrivateBlocks.source(event.getEntityType().name()))) {
            raid(event.blockList());
        } else {
            filter(event.blockList());
        }
    }

    /** A raid (TNT, a creeper): it breaks what is in claims, only claim blocks stay out of it (and a claim that forbids raids, where that is allowed). */
    private void raid(List<Block> blocks) {
        blocks.removeIf(b -> claims.blocks.is(b) || claims.raidBlocked(b));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        filter(event.blockList());
    }

    private void filter(List<Block> blocks) {
        blocks.removeIf(b -> !claims.may(null, Flag.EXPLOSIONS, b) || claims.blocks.is(b));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHanging(HangingBreakEvent event) {
        if (event instanceof org.bukkit.event.hanging.HangingBreakByEntityEvent && ((org.bukkit.event.hanging.HangingBreakByEntityEvent) event).getRemover() != null
                && claims.raid(PrivateBlocks.source(((org.bukkit.event.hanging.HangingBreakByEntityEvent) event).getRemover().getType().name()))) {
            return; // frames and paintings go in a raid like the rest
        }
        if (event.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION && !claims.may(null, Flag.EXPLOSIONS, event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        Entity e = event.getEntity();
        Block b = event.getBlock();
        if (e instanceof FallingBlock) {
            if (event.getTo() == Material.AIR) {
                Origin.set(plugin, e, b.getX(), b.getY(), b.getZ());
                return;
            }
            Location from = Origin.of(plugin, e);
            if (from != null && !reach(from, b.getLocation())) {
                event.setCancelled(true); // the server drops it as an item
            }
            return;
        }
        Player p = Touch.behind(e);
        if (p != null) {
            if (!claims.ask(event, p, Flag.BUILD, b)) {
                event.setCancelled(true);
            }
        } else if (e instanceof Projectile && ((Projectile) e).getShooter() instanceof org.bukkit.projectiles.BlockProjectileSource) {
            if (!reach(((org.bukkit.projectiles.BlockProjectileSource) ((Projectile) e).getShooter()).getBlock(), b)) {
                event.setCancelled(true);
            }
        } else if (!(e instanceof Villager) && !(e instanceof Sheep) && !claims.may(null, Flag.MOB_GRIEF, b)) {
            event.setCancelled(true);
        }
    }

    /** Mobs and arrows on farmland, eggs, plates and buttons. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onStep(EntityInteractEvent event) {
        Block b = event.getBlock();
        Player p = event.getEntity() instanceof Projectile || event.getEntity() instanceof org.bukkit.entity.Item ? Touch.behind(event.getEntity()) : null;
        Flag f = Touch.block(b.getType());
        if (p != null ? f != null && !claims.may(p, f, b) : f == Flag.BUILD && !claims.may(null, Flag.MOB_GRIEF, b)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onForm(EntityBlockFormEvent event) {
        Player p = Touch.behind(event.getEntity());
        if (p != null ? !claims.may(p, Flag.BUILD, event.getBlock()) : !claims.may(null, Flag.MOB_GRIEF, event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        switch (event.getSpawnReason()) {
            case CUSTOM: case COMMAND: case SPAWNER_EGG: case SHOULDER_ENTITY: case BUILD_WITHER:
                return;
            default:
                if (Touch.enemy(event.getEntity()) && !claims.may(null, Flag.MONSTERS, event.getLocation())) {
                    event.setCancelled(true);
                }
        }
    }

    // ---------------------------------------------------------------- fire and plants

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        Player p = event.getPlayer() != null ? event.getPlayer() : Touch.behind(event.getIgnitingEntity());
        Block b = event.getBlock();
        Block by = event.getIgnitingBlock();
        if (p != null ? !claims.ask(event, p, Flag.BUILD, b) : !claims.may(null, Flag.FIRE, b) || by != null && !reach(by, b)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (!claims.may(null, Flag.FIRE, event.getBlock()) || claims.blocks.is(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Fire, mushrooms, vines, grass and sculk. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        String n = event.getNewState().getType().name();
        if (n.endsWith("FIRE") && !claims.may(null, Flag.FIRE, event.getBlock()) || !reach(event.getSource(), event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTree(StructureGrowEvent event) {
        grow(event.getLocation().getBlock(), event.getBlocks());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        grow(event.getBlock(), event.getBlocks());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSponge(SpongeAbsorbEvent event) {
        grow(event.getBlock(), event.getBlocks());
    }

    private void grow(Block from, List<BlockState> blocks) {
        blocks.removeIf(s -> !claims.index().mayReach(s.getWorld().getName(), from.getX(), from.getY(), from.getZ(), s.getX(), s.getY(), s.getZ()));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLeaves(LeavesDecayEvent event) {
        if (!claims.may(null, Flag.LEAVES, event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** The other end of a portal must not be built into the house of somebody. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPortal(PortalCreateEvent event) {
        Entity e = event.getEntity();
        Player p = e instanceof Player ? (Player) e : null;
        if (event.getReason() == PortalCreateEvent.CreateReason.FIRE && p == null) {
            return; // the fire was allowed
        }
        for (BlockState s : event.getBlocks()) {
            if (!claims.may(p, Flag.BUILD, s.getWorld().getName(), s.getX(), s.getY(), s.getZ())) {
                event.setCancelled(true);
                if (p != null) {
                    claims.refuse(event, p, claims.index().at(s.getWorld().getName(), s.getX(), s.getY(), s.getZ()));
                }
                return;
            }
        }
    }
}
