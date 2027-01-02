package me.tearsmilk.bossfy.listener;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.fight.Attacker;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.block.data.Directional;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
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
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.List;

/**
 * Nothing inside an arena can be built, broken or changed by anybody or anything. Admins may work
 * there while no fight is going on ("protection.admin-bypass").
 */
public final class ProtectionListener implements Listener {

    private final BossFyPlugin plugin;

    public ProtectionListener(BossFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Blocks of the arena change right now or will be put back later: strictly nobody may touch them. */
    private boolean frozen(Arena a) {
        return a.working() || plugin.fights().in(a.id) != null;
    }

    private Arena at(Block block) {
        return plugin.arenas().at(block);
    }

    private boolean guards(Block block, Player player) {
        Arena a = at(block);
        return a != null && (frozen(a) || !player.hasPermission("bossfy.admin") || !plugin.getConfig().getBoolean("protection.admin-bypass"));
    }

    private void stop(Cancellable event, Block block) {
        if (at(block) != null) {
            event.setCancelled(true);
        }
    }

    private void refuse(Cancellable event, Player player) {
        event.setCancelled(true);
        plugin.messages().send(player, "arena.protected");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (guards(event.getBlock(), event.getPlayer())) {
            refuse(event, event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        boolean inside = guards(event.getBlock(), event.getPlayer());
        if (event instanceof BlockMultiPlaceEvent) { // a bed or a door from outside may end inside
            for (BlockState part : ((BlockMultiPlaceEvent) event).getReplacedBlockStates()) {
                inside |= guards(part.getBlock(), event.getPlayer());
            }
        }
        if (inside) {
            refuse(event, event.getPlayer());
        }
    }

    /** Hoes, shovels, bone meal, flint: block changes that have no event of their own on every version. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null || event.getAction() == Action.LEFT_CLICK_BLOCK || !guards(b, event.getPlayer())
                || plugin.wand().is(event.getItem())) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true);
            return;
        }
        event.setUseInteractedBlock(Event.Result.DENY);
        if (event.getItem() != null && builds(event.getItem().getType())) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    /** Things that change blocks or stay in the arena. Bows, shields, pearls, potions and food work as anywhere. */
    private static boolean builds(Material m) {
        String n = m.name();
        return m.isBlock() && !m.isEdible() || n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.endsWith("BUCKET") && m != Material.MILK_BUCKET
                || n.endsWith("_BOAT") || n.endsWith("_RAFT") || n.endsWith("MINECART") || n.endsWith("_SPAWN_EGG") || n.endsWith("ITEM_FRAME")
                || n.endsWith("_DYE") || n.endsWith("INK_SAC") || n.equals("HONEYCOMB") || m == Material.BONE_MEAL || m == Material.FLINT_AND_STEEL
                || m == Material.FIRE_CHARGE || m == Material.ARMOR_STAND || m == Material.END_CRYSTAL || m == Material.PAINTING || m == Material.LEAD;
    }

    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        if (guards(event.getBlockClicked().getRelative(event.getBlockFace()), event.getPlayer()) || guards(event.getBlockClicked(), event.getPlayer())) {
            refuse(event, event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        if (guards(event.getBlockClicked(), event.getPlayer())) {
            refuse(event, event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        if (event.getPlayer() != null && guards(event.getBlock().getRelative(event.getBlockFace()), event.getPlayer())) {
            refuse(event, event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangBreak(HangingBreakEvent event) {
        if (plugin.arenas().at(event.getEntity().getLocation()) == null) {
            return;
        }
        Entity by = event instanceof HangingBreakByEntityEvent ? ((HangingBreakByEntityEvent) event).getRemover() : null;
        if (!(by instanceof Player) || guards(event.getEntity().getLocation().getBlock(), (Player) by)) {
            event.setCancelled(true);
        }
    }

    /** Frames, stands and other furniture of the arena. */
    @EventHandler(ignoreCancelled = true)
    public void onFurniture(EntityDamageEvent event) {
        Entity e = event.getEntity();
        if (e instanceof Hanging || e instanceof ArmorStand && plugin.entities().fight(e) == null) {
            Player by = event instanceof EntityDamageByEntityEvent ? Attacker.of(((EntityDamageByEntityEvent) event).getDamager()) : null;
            if (plugin.arenas().at(e.getLocation()) != null && (by == null || guards(e.getLocation().getBlock(), by))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrame(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Hanging && guards(event.getRightClicked().getLocation().getBlock(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        if (guards(event.getRightClicked().getLocation().getBlock(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        stop(event, event.getBlock().getRelative(event.getDirection()));
        piston(event, event.getBlocks(), event.getDirection());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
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
    public void onDispense(BlockDispenseEvent event) {
        if (event.getBlock().getBlockData() instanceof Directional) {
            stop(event, event.getBlock().getRelative(((Directional) event.getBlock().getBlockData()).getFacing()));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSponge(SpongeAbsorbEvent event) {
        event.getBlocks().removeIf(b -> at(b.getBlock()) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTree(StructureGrowEvent event) {
        event.getBlocks().removeIf(b -> at(b.getBlock()) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBoneMeal(BlockFertilizeEvent event) {
        event.getBlocks().removeIf(b -> at(b.getBlock()) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        nature(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        nature(event);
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

    private <E extends BlockEvent & Cancellable> void nature(E event) {
        stop(event, event.getBlock());
    }

    /** Torches over a changed floor, sand at its edge: nothing reacts until the blocks are back. */
    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        Arena a = at(event.getBlock());
        if (a != null && frozen(a)) {
            event.setCancelled(true);
        }
    }
}
