package me.tearsmilk.minesfy.listener;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.mine.Mine;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The mine's own region. Players may dig inside and change nothing else, neither
 * there nor in the border around it. With WorldGuard mode only the rules that
 * WorldGuard does not have stay active.
 */
public final class ProtectionListener implements Listener {

    private final MinesFyPlugin plugin;

    public ProtectionListener(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    private static boolean bypass(Player p) {
        return p.getGameMode() == GameMode.CREATIVE && p.hasPermission("minesfy.admin");
    }

    /** What login, jail and anti-cheat plugins cancel early stays cancelled; region plugins act later. */
    private final ThreadLocal<BlockBreakEvent> forbidden = new ThreadLocal<>();

    @EventHandler(priority = EventPriority.LOW)
    public void onBreakEarly(BlockBreakEvent event) {
        forbidden.set(event.isCancelled() ? event : null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Mine m = plugin.store().at(block.getLocation(), true);
        Player player = event.getPlayer();
        if (m == null || bypass(player)) {
            return;
        }
        if (!m.contains(block.getLocation(), 0)) {
            if (m.region == Mine.Region.BUILTIN) {
                event.setCancelled(true);
            }
            return;
        }
        boolean resetting;
        synchronized (m) {
            resetting = m.resetting;
        }
        if (resetting) {
            event.setCancelled(true);
            return;
        }
        if (!plugin.service().mayMine(player, m)) {
            event.setCancelled(true);
            plugin.messages().send(player, "mine.no-permission", "mine", m.name);
            return;
        }
        if (m.region == Mine.Region.NONE) {
            return;
        }
        if (!plugin.service().isContent(m, block.getType())) {
            event.setCancelled(true); // the ground and the scenery of a lumber mine
        } else if (m.region == Mine.Region.BUILTIN && forbidden.get() != event
                && plugin.getConfig().getBoolean("region.override-protection", true)) {
            event.setCancelled(false); // a mine may stand inside a protected spawn
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBroken(BlockBreakEvent event) {
        Mine m = plugin.store().at(event.getBlock().getLocation(), false);
        if (m != null && plugin.service().isContent(m, event.getBlock().getType())) {
            plugin.service().mined(m);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent event) {
        if (!plugin.getConfig().getBoolean("auto-pickup", false) || plugin.store().at(event.getBlock().getLocation(), false) == null) {
            return;
        }
        Iterator<Item> it = event.getItems().iterator();
        while (it.hasNext()) {
            Item item = it.next();
            Map<Integer, ItemStack> rest = event.getPlayer().getInventory().addItem(item.getItemStack());
            if (rest.isEmpty()) {
                it.remove();
            } else {
                item.setItemStack(rest.values().iterator().next());
            }
        }
    }

    // ---- everything else that could change a mine --------------------------

    private boolean guarded(Block block) {
        Mine m = plugin.store().at(block.getLocation(), true);
        return m != null && m.region == Mine.Region.BUILTIN;
    }

    private boolean inside(Block block) {
        Mine m = plugin.store().at(block.getLocation(), false);
        return m != null && m.region != Mine.Region.NONE;
    }

    private void player(Cancellable event, Player p, Block block) {
        if ((guarded(block) || inside(block)) && !bypass(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        player(event, event.getPlayer(), event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        player(event, event.getPlayer(), event.getBlockClicked().getRelative(event.getBlockFace()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        player(event, event.getPlayer(), event.getBlockClicked());
    }

    /** Stripping logs, making paths and farmland, bone meal: right clicks that change a block without breaking it. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || event.getItem() == null || bypass(event.getPlayer())) {
            return;
        }
        String item = event.getItem().getType().name();
        if ((item.endsWith("_AXE") || item.endsWith("_SHOVEL") || item.endsWith("_HOE") || item.equals("BONE_MEAL")
                || item.equals("FLINT_AND_STEEL") || item.equals("FIRE_CHARGE")) && (guarded(block) || inside(block))) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(StructureGrowEvent event) {
        event.getBlocks().removeIf(b -> guarded(b.getBlock()) || inside(b.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (inside(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.sched().entityLater(player, () -> {
            Mine m = plugin.store().at(player.getLocation(), true);
            if (m != null) {
                plugin.service().freeIfStuck(player, m);
            }
        }, 5L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> guarded(b) || inside(b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> guarded(b) || inside(b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        piston(event, event.getBlocks(), event.getDirection());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        piston(event, event.getBlocks(), event.getDirection());
    }

    private void piston(Cancellable event, List<Block> blocks, org.bukkit.block.BlockFace to) {
        for (Block b : blocks) {
            if (inside(b) || inside(b.getRelative(to))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /** Sand and gravel stay where they are, otherwise a sand mine collapses after the first block. */
    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock ? !plugin.getConfig().getBoolean("region.gravity", false) && inside(event.getBlock())
                : !(event.getEntity() instanceof Player) && inside(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLiquid(BlockFromToEvent event) {
        if (inside(event.getToBlock()) && !inside(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (inside(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        if (inside(event.getBlock())) {
            event.setCancelled(true);
        }
    }
}
