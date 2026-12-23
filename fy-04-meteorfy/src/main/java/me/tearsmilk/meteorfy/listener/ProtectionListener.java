package me.tearsmilk.meteorfy.listener;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.meteor.Cell;
import me.tearsmilk.meteorfy.meteor.Meteor;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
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
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.List;

/**
 * Inside the zone of a meteorite only its own blocks can be mined. Everything else
 * is frozen, for admins too: a changed neighbour block could make the restored
 * terrain differ from the original.
 */
public final class ProtectionListener implements Listener {

    private final MeteorFyPlugin plugin;

    public ProtectionListener(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Meteor at(Block block) {
        Meteor m = plugin.meteors().current();
        return m != null && m.guards() && m.site.contains(block) ? m : null;
    }

    private void stop(Cancellable event, Block block) {
        if (at(block) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) {
        Meteor m = at(event.getBlock());
        if (m == null) {
            return;
        }
        boolean refused = event.isCancelled() && !plugin.getConfig().getBoolean("protection.override-other-plugins", false);
        event.setCancelled(true); // the vanilla break never happens: no drops, no neighbour updates
        if (refused) {
            return;
        }
        boolean ours = m.blocks.containsKey(Cell.key(event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ()));
        if (!plugin.meteors().mine(m, event.getBlock(), event.getPlayer()) && !ours) {
            plugin.messages().send(event.getPlayer(), "mine.protected");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        boolean inside = at(event.getBlock()) != null;
        if (event instanceof BlockMultiPlaceEvent) { // a bed or a door from outside may end inside
            for (BlockState part : ((BlockMultiPlaceEvent) event).getReplacedBlockStates()) {
                inside |= at(part.getBlock()) != null;
            }
        }
        if (inside) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "mine.protected");
        }
    }

    /** Hoes, shovels, bone meal, flint: block changes that have no event of their own on every version. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null || event.getAction() == Action.LEFT_CLICK_BLOCK || at(b) == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true);
            return;
        }
        event.setUseInteractedBlock(Event.Result.DENY);
        if (event.getItem() != null && !event.getItem().getType().isEdible()) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        stop(event, event.getBlockClicked().getRelative(event.getBlockFace()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        stop(event, event.getBlockClicked());
    }

    @EventHandler(ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        stop(event, event.getBlock());
        stop(event, event.getBlock().getRelative(event.getBlockFace()));
        Meteor m = plugin.meteors().current();
        if (m != null && m.guards() && m.site.world.equals(event.getEntity().getWorld())
                && m.site.box().overlaps(event.getEntity().getBoundingBox())) {
            event.setCancelled(true); // the edge of a large painting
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

    /** Flowers over the crater, sand at its edge: nothing reacts until the ground is back. */
    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        Meteor m = plugin.meteors().current();
        if (m != null && m.frozen() && m.guards() && m.site.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }
}
