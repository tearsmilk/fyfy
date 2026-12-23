package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.TrophyFyPlugin;
import me.tearsmilk.trophyfy.trophy.TrophyItemFactory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Item-mode mechanics: pickup -> bearer, drop/death -> release, anti-despawn, anti-bank. */
public final class TrophyItemListener implements Listener {

    private final TrophyFyPlugin plugin;

    public TrophyItemListener(TrophyFyPlugin plugin) {
        this.plugin = plugin;
    }

    private TrophyItemFactory items() {
        return plugin.hunt().trophyItems();
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        if (!items().isTrophy(stack)) {
            return;
        }
        if (!plugin.hunt().isLive(stack)) {
            event.setCancelled(true); // left over from a finished hunt
            event.getItem().remove();
        } else if (!(event.getEntity() instanceof Player)) {
            event.setCancelled(true); // mobs may not carry the trophy
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickedUp(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player && plugin.hunt().isLive(event.getItem().getItemStack())) {
            Player player = (Player) event.getEntity();
            plugin.hunt().pickedFromGround(event.getItem());
            plugin.hunt().onTrophyPickedUp(player);
            plugin.hunt().onTrophyTaken(player, items().id(event.getItem().getItemStack()));
        }
    }

    /** Ways to hide the trophy that only trophy.block-hiding closes. */
    private boolean strict(ItemStack stack) {
        return plugin.config().blockHiding && items().isTrophy(stack);
    }

    /** Hoppers would hide the trophy. */
    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent event) {
        if (strict(event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!plugin.hunt().isLive(event.getItemDrop().getItemStack())) {
            return;
        }
        Player player = event.getPlayer();
        plugin.hunt().decorateDroppedTrophy(event.getItemDrop());
        if (!plugin.hunt().playerHoldsTrophy(player)) { // may carry a second one
            plugin.hunt().onTrophyReleased(player.getUniqueId());
        }
        plugin.hunt().broadcast(plugin.messages().line("trophy.dropped", "player", player.getName()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        List<ItemStack> trophies = new ArrayList<>();
        // Trophies that would normally drop (keepInventory off).
        Iterator<ItemStack> it = event.getDrops().iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            if (items().isTrophy(stack)) {
                trophies.add(stack.clone());
                it.remove();
            }
        }
        // Trophies retained in the inventory (keepInventory on): force them out.
        if (event.getKeepInventory()) {
            ItemStack[] contents = victim.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) {
                if (items().isTrophy(contents[i])) {
                    trophies.add(contents[i].clone());
                    victim.getInventory().setItem(i, null);
                }
            }
        }
        List<String> ids = new ArrayList<>();
        for (ItemStack trophy : trophies) {
            if (plugin.hunt().isLive(trophy)) { // leftovers of a finished hunt just disappear
                ids.add(items().id(trophy));
                plugin.hunt().dropTrophy(victim.getLocation(), trophy);
            }
        }
        if (!ids.isEmpty()) {
            plugin.hunt().onTrophyReleased(victim.getUniqueId());
            Player killer = victim.getKiller();
            if (killer != null && !killer.equals(victim)) {
                plugin.hunt().onBearerSlain(ids, killer);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent event) {
        if (plugin.config().preventDespawn && plugin.hunt().isLive(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** Stop players stashing the trophy in a chest / ender chest to hide or bank it; a trophy that got there may be taken out. */
    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        boolean inTop = event.getRawSlot() >= 0 && event.getRawSlot() < event.getView().getTopInventory().getSize();
        InventoryType top = event.getView().getTopInventory().getType();
        boolean own = top == InventoryType.CRAFTING || top == InventoryType.PLAYER || top == InventoryType.CREATIVE;
        if (!own && (items().isTrophy(cursor) ? inTop : items().isTrophy(current) && !inTop)) {
            event.setCancelled(true);
        } else if (plugin.config().blockHiding) {
            closeLoopholes(event, own, inTop);
        }
    }

    private void closeLoopholes(InventoryClickEvent event, boolean own, boolean inTop) {
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        boolean swapped = event.getHotbarButton() >= 0
                && items().isTrophy(event.getWhoClicked().getInventory().getItem(event.getHotbarButton()))
                || event.getClick().name().equals("SWAP_OFFHAND")
                && items().isTrophy(event.getWhoClicked().getInventory().getItemInOffHand());
        boolean trophy = items().isTrophy(current) || items().isTrophy(cursor);
        boolean grid = event.getView().getTopInventory().getType() == InventoryType.CRAFTING && event.getRawSlot() < 5;
        if (swapped && inTop && (!own || grid) || items().isTrophy(cursor) && inTop && grid
                || trophy && (bundle(current) || bundle(cursor))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!strict(event.getOldCursor())) {
            return;
        }
        int size = event.getView().getTopInventory().getSize();
        for (int slot : event.getRawSlots()) {
            if (slot < size) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /** Item frames, armour stands and mobs that take an item from the hand. */
    @EventHandler(ignoreCancelled = true)
    public void onEntityUse(PlayerInteractEntityEvent event) {
        String type = event.getRightClicked().getType().name();
        if (type.contains("ITEM_FRAME") || type.equals("ALLAY") || type.equals("COPPER_GOLEM")) {
            if (strict(event.getPlayer().getInventory().getItem(event.getHand()))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (strict(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    /** Pots and shelves take any item; a trophy may also be a block (trophy.item.material). */
    @EventHandler(ignoreCancelled = true)
    public void onBlockUse(PlayerInteractEvent event) {
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null && strict(event.getItem())) {
            String type = event.getClickedBlock().getType().name();
            if (type.equals("DECORATED_POT") || type.endsWith("_SHELF")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (items().isTrophy(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent event) {
        if (items().isTrophy(event.getItem())) {
            event.setCancelled(true);
        }
    }

    private static boolean bundle(ItemStack stack) {
        return stack != null && stack.getType().name().endsWith("BUNDLE");
    }
}
