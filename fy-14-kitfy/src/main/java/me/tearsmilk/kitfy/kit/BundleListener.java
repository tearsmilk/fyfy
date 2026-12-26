package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.KitFyPlugin;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** A bundle is opened with a right click and good for nothing else: not a container, not a block, no ingredient. */
public final class BundleListener implements Listener {

    private final KitFyPlugin plugin;

    public BundleListener(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean ours(ItemStack item) {
        return plugin.bundles().is(item);
    }

    /** Also in regions where nothing may be used: the click has nothing to do with the block. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK || !ours(event.getItem()) || event.getHand() == null) {
            return;
        }
        event.setCancelled(true);
        event.setUseItemInHand(Event.Result.DENY);
        Player p = event.getPlayer();
        EquipmentSlot hand = event.getHand();
        Tag tag = plugin.bundles().read(event.getItem());
        if (p.isSneaking() && tag != null && plugin.getConfig().getBoolean("bundles.preview", true)) {
            plugin.sched().entity(p, () -> plugin.menus().preview(p, tag.kit));
            return;
        }
        plugin.claims().use(p, hand);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntity(PlayerInteractEntityEvent event) {
        ItemStack item = event.getHand() == EquipmentSlot.OFF_HAND ? event.getPlayer().getInventory().getItemInOffHand() : event.getPlayer().getInventory().getItemInMainHand();
        if (ours(item)) { // an item frame, a villager, an allay
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntity(PlayerInteractAtEntityEvent event) {
        onEntity((PlayerInteractEntityEvent) event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        if (ours(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent event) {
        if (ours(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEat(PlayerItemConsumeEvent event) {
        if (ours(event.getItem())) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- inventories

    private boolean storable() {
        return plugin.getConfig().getBoolean("bundles.storable", false);
    }

    /** Chests may be allowed, a place where something is made of it never. */
    private boolean forbidden(InventoryType type) {
        switch (type) {
            case PLAYER:
            case CREATIVE:
                return false;
            case CHEST:
            case ENDER_CHEST:
            case BARREL:
            case SHULKER_BOX:
                return !storable();
            default:
                return true;
        }
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        ItemStack key = event.getClick() == ClickType.NUMBER_KEY ? event.getWhoClicked().getInventory().getItem(event.getHotbarButton())
                : event.getClick().name().equals("SWAP_OFFHAND") ? event.getWhoClicked().getInventory().getItemInOffHand() : null;
        boolean held = ours(cursor);
        boolean there = ours(current);
        boolean byKey = ours(key);
        if (!held && !there && !byKey || event.getClickedInventory() == null) {
            return; // thrown out of the window: that is allowed
        }
        // the game puts items into real bundles when one is clicked with the other
        if (held && !empty(current) || there && !empty(cursor) || there && event.getClick() == ClickType.RIGHT) {
            event.setCancelled(true);
            return;
        }
        InventoryType top = event.getView().getTopInventory().getType();
        InventoryType clicked = event.getClickedInventory().getType();
        boolean into = (held || byKey) && forbidden(clicked) || there && event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY && clicked == InventoryType.PLAYER
                && top != InventoryType.CRAFTING && forbidden(top);
        if (into) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (ours(event.getOldCursor())) {
            int top = event.getView().getTopInventory().getSize();
            if (event.getRawSlots().stream().anyMatch(s -> s < top) && forbidden(event.getView().getTopInventory().getType())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHopper(InventoryMoveItemEvent event) {
        if (!storable() && ours(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSuck(InventoryPickupItemEvent event) {
        if (!storable() && ours(event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDispense(BlockDispenseEvent event) {
        if (ours(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** Whatever way it got there. */
    @EventHandler(priority = EventPriority.LOW)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (ours(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }
}
