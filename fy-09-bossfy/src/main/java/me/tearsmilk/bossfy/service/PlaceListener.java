package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Clicks on altars and NPCs, and what protects them. */
final class PlaceListener implements Listener {

    private final BossFyPlugin plugin;
    private final ServiceModule service;
    private final Places places;

    PlaceListener(BossFyPlugin plugin, ServiceModule service) {
        this.plugin = plugin;
        this.service = service;
        this.places = service.places();
    }

    /** An altar or NPC was clicked. */
    private void visit(Player p, Places.Place at) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (service.cores().of(hand) != null) {
            service.cores().use(p, at.arena);
        } else if (p.hasPermission("bossfy.use")) {
            // an inventory may not be opened inside this event
            plugin.sched().entity(p, () -> service.menus().shop(p));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        boolean right = event.getAction() == Action.RIGHT_CLICK_BLOCK || event.getAction() == Action.RIGHT_CLICK_AIR;
        if (!right) {
            return;
        }
        Places.Place altar = event.getAction() == Action.RIGHT_CLICK_BLOCK ? places.altar(event.getClickedBlock()) : null;
        boolean core = service.cores().of(event.getItem()) != null;
        if (altar == null && !core) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY); // a core is never thrown, eaten or placed
        if (altar != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                visit(event.getPlayer(), altar);
            }
        } else if (event.getHand() == EquipmentSlot.HAND) {
            if (plugin.getConfig().getBoolean("cores.use-anywhere")) {
                event.setCancelled(true);
                service.cores().use(event.getPlayer(), null);
            } else if (event.getAction() == Action.RIGHT_CLICK_AIR || !event.getClickedBlock().getType().isInteractable()) {
                plugin.messages().send(event.getPlayer(), "core.where");
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onNpc(PlayerInteractEntityEvent event) {
        npc(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onNpc(PlayerInteractAtEntityEvent event) {
        if (places.ours(event.getRightClicked())) {
            event.setCancelled(true); // the plain event of the same click does the work
        }
    }

    private void npc(PlayerInteractEntityEvent event) {
        Entity e = event.getRightClicked();
        if (places.ours(e)) {
            event.setCancelled(true);
            Places.Place p = places.npc(e);
            if (p != null && event.getHand() == EquipmentSlot.HAND) {
                visit(event.getPlayer(), p);
            }
        } else if (service.cores().of(event.getPlayer().getInventory().getItem(event.getHand() == EquipmentSlot.HAND
                ? event.getPlayer().getInventory().getHeldItemSlot() : 40)) != null) {
            event.setCancelled(true); // not into a frame, a stand or an allay
        }
    }

    /** NPCs of Citizens. Its classes are reached by name, so it need not be there. */
    @SuppressWarnings("unchecked")
    boolean citizens() {
        try {
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("net.citizensnpcs.api.event.NPCRightClickEvent");
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.NORMAL, (listener, event) -> {
                if (!type.isInstance(event)) {
                    return;
                }
                try {
                    Object npc = event.getClass().getMethod("getNPC").invoke(event);
                    Class<?> api = Class.forName("net.citizensnpcs.api.npc.NPC");
                    Places.Place p = places.get(Places.Kind.CITIZENS, String.valueOf(api.getMethod("getId").invoke(npc)));
                    if (p != null) {
                        ((Cancellable) event).setCancelled(true);
                        visit((Player) event.getClass().getMethod("getClicker").invoke(event), p);
                    }
                } catch (ReflectiveOperationException e) {
                    plugin.trouble("Citizens", e);
                }
            }, plugin);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the block

    private void keep(Cancellable event, Block b) {
        if (places.altar(b) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (places.altar(event.getBlock()) != null) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), event.getPlayer().hasPermission("bossfy.admin") ? "altar.protected-admin" : "altar.protected");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (service.cores().of(event.getItemInHand()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> places.altar(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> places.altar(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        piston(event, event.getBlocks());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        piston(event, event.getBlocks());
    }

    private void piston(Cancellable event, List<Block> blocks) {
        blocks.forEach(b -> keep(event, b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        keep(event, event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        keep(event, event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        keep(event, event.getToBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        keep(event, event.getBlock());
    }

    // ---------------------------------------------------------------- the NPC

    private void keep(Cancellable event, Entity e) {
        if (places.ours(e)) {
            event.setCancelled(true);
        }
    }

    /** A region that forbids mobs may not forbid the NPC the admin has put there. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(CreatureSpawnEvent event) {
        if (places.spawning()) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        keep(event, event.getEntity());
    }

    @EventHandler
    public void onFire(EntityCombustEvent event) {
        keep(event, event.getEntity());
    }

    @EventHandler
    public void onTarget(EntityTargetEvent event) {
        if (event.getTarget() != null) {
            keep(event, event.getTarget());
        }
    }

    @EventHandler
    public void onTransform(EntityTransformEvent event) {
        keep(event, event.getEntity());
    }

    @EventHandler
    public void onPortal(EntityPortalEvent event) {
        keep(event, event.getEntity());
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent event) {
        keep(event, event.getEntity());
    }

    @EventHandler
    public void onVehicle(VehicleEnterEvent event) {
        keep(event, event.getEntered());
    }

    @EventHandler
    public void onStand(PlayerArmorStandManipulateEvent event) {
        keep(event, event.getRightClicked());
    }

    /** A core is not an ingredient. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack i : event.getInventory().getMatrix()) {
            if (event.getInventory().getResult() != null && service.cores().of(i) != null) {
                event.getInventory().setResult(null);
            }
        }
    }
}
