package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.MoistureChangeEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nothing can be built, mined, burnt or washed away on a mountain and right next to it, by admins neither: the land
 * comes back exactly only when nobody has changed it in between, and the mountain is no quarry.
 */
final class ZoneProtection implements Listener {

    /** Mobs that come without anybody wanting them. Names: not every version has all. */
    private static final Set<String> BY_ITSELF = new HashSet<>(Arrays.asList("NATURAL", "JOCKEY", "MOUNT", "PATROL", "REINFORCEMENTS", "RAID", "LIGHTNING"));

    private final EventyFyPlugin plugin;
    private final Mountains mountains;
    private final Map<UUID, Long> told = new ConcurrentHashMap<>();
    /** Asked for every block update of the server, so it listens only while there is a mountain. */
    private final Listener physics = new Physics();
    private boolean watching;

    ZoneProtection(EventyFyPlugin plugin, Mountains mountains) {
        this.plugin = plugin;
        this.mountains = mountains;
    }

    /** Global thread, or the thread that disables the plugin. */
    synchronized void watch(boolean on) {
        if (on == watching) {
            return;
        }
        watching = on;
        if (on) {
            plugin.getServer().getPluginManager().registerEvents(physics, plugin);
        } else {
            HandlerList.unregisterAll(physics);
            told.clear();
        }
    }

    private Mountain at(Block b) {
        for (Mountain m : mountains.active()) {
            if (m.place.world.equals(b.getWorld()) && m.contains(b.getX(), b.getY(), b.getZ())) {
                return m;
            }
        }
        return null;
    }

    private boolean guarded(Block b) {
        return at(b) != null;
    }

    private void stop(Cancellable event, Block b) {
        if (guarded(b)) {
            event.setCancelled(true);
        }
    }

    private void tell(Player p) {
        long now = System.currentTimeMillis();
        Long last = told.get(p.getUniqueId());
        if (last == null || now - last > 3000) {
            told.put(p.getUniqueId(), now);
            plugin.messages().send(p, "terrain.protected");
        }
    }

    // ---- players ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (guarded(event.getBlock())) {
            event.setCancelled(true);
            tell(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        boolean inside = guarded(event.getBlock());
        if (event instanceof BlockMultiPlaceEvent) { // a bed or a door from outside may end inside
            for (BlockState part : ((BlockMultiPlaceEvent) event).getReplacedBlockStates()) {
                inside |= guarded(part.getBlock());
            }
        }
        if (inside) {
            event.setCancelled(true);
            tell(event.getPlayer());
        }
    }

    /** Hoes, shovels, bone meal, flint: block changes that have no event of their own on every version. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null || event.getAction() == Action.LEFT_CLICK_BLOCK) {
            return;
        }
        Mountain m = at(b);
        if (m == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) { // trampled fields and eggs; plates and tripwires of somebody go on
            if (m.owns(b) || b.getType() == Material.FARMLAND || b.getType().name().contains("EGG")) {
                event.setCancelled(true);
            }
            return;
        }
        if (m.owns(b) && (m.built(b) || !(b.getState() instanceof TileState))) { // a chest of the event is only a look
            event.setUseInteractedBlock(Event.Result.DENY);
        }
        if (event.getItem() != null && changes(event.getItem().getType().name())) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    private static boolean changes(String item) {
        return item.endsWith("_HOE") || item.endsWith("_SHOVEL") || item.endsWith("_AXE") || item.equals("BONE_MEAL") || item.equals("SHEARS")
                || item.equals("FLINT_AND_STEEL") || item.equals("FIRE_CHARGE") || item.endsWith("BUCKET") && !item.equals("MILK_BUCKET")
                || item.equals("ARMOR_STAND") || item.endsWith("ITEM_FRAME") || item.equals("PAINTING") || item.equals("HONEYCOMB")
                || item.equals("LEAD") || item.equals("END_CRYSTAL") || item.equals("BRUSH");
    }

    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        stop(event, event.getBlockClicked());
        stop(event, event.getBlockClicked().getRelative(event.getBlockFace()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        stop(event, event.getBlockClicked());
        stop(event, event.getBlockClicked().getRelative(event.getBlockFace()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        stop(event, event.getBlock());
        stop(event, event.getBlock().getRelative(event.getBlockFace()));
    }

    /** Pictures that were here before must not fall when the blocks around them change. */
    @EventHandler(ignoreCancelled = true)
    public void onHangBreak(HangingBreakEvent event) {
        if (event.getCause() != HangingBreakEvent.RemoveCause.DEFAULT) {
            stop(event, event.getEntity().getLocation().getBlock());
        }
    }

    // ---- force -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::guarded);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::guarded);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        stop(event, event.getBlock());
        stop(event, event.getBlock().getRelative(event.getDirection()));
        piston(event, event.getBlocks(), event.getDirection());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        stop(event, event.getBlock());
        piston(event, event.getBlocks(), event.getDirection());
    }

    private void piston(Cancellable event, List<Block> blocks, BlockFace to) {
        for (Block b : blocks) {
            stop(event, b);
            stop(event, b.getRelative(to));
            stop(event, b.getRelative(to.getOppositeFace()));
        }
    }

    /** Falling sand, endermen, sheep, ravagers. */
    @EventHandler(ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        stop(event, event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onLiquid(BlockFromToEvent event) {
        stop(event, event.getToBlock());
        stop(event, event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onLevel(FluidLevelChangeEvent event) {
        stop(event, event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        stop(event, event.getBlock());
        if (event.getBlock().getBlockData() instanceof Directional) {
            stop(event, event.getBlock().getRelative(((Directional) event.getBlock().getBlockData()).getFacing()));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSponge(SpongeAbsorbEvent event) {
        event.getBlocks().removeIf(b -> guarded(b.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onTree(StructureGrowEvent event) {
        for (BlockState b : event.getBlocks()) {
            stop(event, b.getBlock());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PortalCreateEvent event) {
        for (BlockState b : event.getBlocks()) {
            stop(event, b.getBlock());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBoneMeal(BlockFertilizeEvent event) {
        event.getBlocks().removeIf(b -> guarded(b.getBlock()));
    }

    // ---- nature ----------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        nature(event);
        if (event.getIgnitingBlock() != null) {
            stop(event, event.getIgnitingBlock()); // the lava of the mountain lights nothing around it either
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        nature(event);
        stop(event, event.getSource());
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(BlockGrowEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDry(MoistureChangeEvent event) {
        nature(event);
    }

    private <E extends BlockEvent & Cancellable> void nature(E event) {
        stop(event, event.getBlock());
    }

    /** Flowers next to the mountain, sand and water at its edge: nothing reacts until the land is back. */
    private final class Physics implements Listener {

        @EventHandler(ignoreCancelled = true)
        public void onPhysics(BlockPhysicsEvent event) {
            stop(event, event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (BY_ITSELF.contains(event.getSpawnReason().name()) && !plugin.getConfig().getBoolean("protection.monsters", false)
                && mountains.at(event.getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    // ---- fights ----------------------------------------------------------------------

    /** Own rule for fights in the whole zone of the event: on, off, or like everywhere. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFight(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || mountains.active().isEmpty()) {
            return;
        }
        Entity by = event.getDamager();
        if (by instanceof Projectile && ((Projectile) by).getShooter() instanceof Player) {
            by = (Player) ((Projectile) by).getShooter();
        }
        if (!(by instanceof Player) || by.equals(event.getEntity())) {
            return;
        }
        Location at = event.getEntity().getLocation();
        for (Mountain m : mountains.active()) {
            if (m.covered() ? m.under(at) : m.place.inZone(at)) {
                String rule = m.covered() ? String.valueOf(plugin.getConfig().get("protection.pvp-tree", "on"))
                        : String.valueOf(plugin.getConfig().get("protection.pvp", "default"));
                if (rule.equalsIgnoreCase("on") || rule.equalsIgnoreCase("true")) {
                    event.setCancelled(false);
                } else if (rule.equalsIgnoreCase("off") || rule.equalsIgnoreCase("false")) {
                    event.setCancelled(true);
                }
                return;
            }
        }
    }
}
