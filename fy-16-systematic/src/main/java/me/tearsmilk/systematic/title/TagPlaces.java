package me.tearsmilk.systematic.title;

import io.papermc.paper.datacomponent.DataComponentTypes;
import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.pebble.Pebble;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A title tag lies only in the inventory of a player: no container, no crafting grid, no frame, no bundle, no menu of another
 * plugin. It goes to others only through /trade (whose window takes it from his inventory itself) and commands of an auction
 * that take it from his hand. The menus of Systematic cancel every click themselves, so they never come here.
 */
public final class TagPlaces implements Listener {

    private final SystematicPlugin plugin;
    private final TitleMechanic titles;
    private final Map<UUID, Long> told = new HashMap<>();

    public TagPlaces(SystematicPlugin plugin, TitleMechanic titles) {
        this.plugin = plugin;
        this.titles = titles;
    }

    private boolean tag(ItemStack item) {
        return titles.isTitleTag(item);
    }

    private void refuse(Cancellable event, Player p) {
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        if (now - told.getOrDefault(p.getUniqueId(), 0L) > 1000) {
            told.put(p.getUniqueId(), now);
            p.sendActionBar(Pebble.component(plugin.messages().raw("titles.not-here", "")));
        }
    }

    private static boolean bundle(ItemStack item) {
        return item != null && item.hasData(DataComponentTypes.BUNDLE_CONTENTS);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        boolean lies = tag(e.getCurrentItem());
        boolean held = tag(e.getCursor());
        boolean key = e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0 && tag(p.getInventory().getItem(e.getHotbarButton()));
        boolean offhand = e.getClick() == ClickType.SWAP_OFFHAND && tag(p.getInventory().getItemInOffHand());
        if (e instanceof InventoryCreativeEvent) {
            if ((lies || held) && !p.hasPermission("systematic.admin")) {
                refuse(e, p);
            }
            return;
        }
        if (held && bundle(e.getCurrentItem()) || lies && bundle(e.getCursor()) || lies && e.getAction() == InventoryAction.CLONE_STACK) {
            refuse(e, p);
            return;
        }
        if (!lies && !held && !key && !offhand) {
            return;
        }
        Inventory top = e.getView().getTopInventory();
        boolean inTop = e.getRawSlot() >= 0 && e.getRawSlot() < top.getSize(); // in his own inventory the top is the crafting grid
        if (inTop && (held && e.getAction() != InventoryAction.COLLECT_TO_CURSOR || key || offhand)) {
            refuse(e, p);
        } else if (!inTop && lies && e.isShiftClick() && top.getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) {
            refuse(e, p); // from his half into the other
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (tag(e.getOldCursor()) && e.getWhoClicked() instanceof Player p && e.getRawSlots().stream().anyMatch(s -> s < top.getSize())) {
            refuse(e, p);
        }
    }

    /** What he holds when a window closes goes back into his inventory, not onto the ground. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p && tag(p.getItemOnCursor())) {
            ItemStack hand = p.getItemOnCursor();
            p.setItemOnCursor(null);
            Map<Integer, ItemStack> left = p.getInventory().addItem(hand);
            if (!left.isEmpty()) {
                p.setItemOnCursor(left.values().iterator().next());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent e) {
        if (tag(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (tag(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    /** Allays, foxes, zombies... only players. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player) && tag(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (tag(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrame(PlayerItemFrameChangeEvent e) {
        if (e.getAction() == PlayerItemFrameChangeEvent.ItemFrameChangeAction.PLACE && tag(e.getItemStack())) {
            refuse(e, e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        if (tag(e.getPlayerItem())) {
            refuse(e, e.getPlayer());
        }
    }
}
