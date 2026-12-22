package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.TrophyFyPlugin;
import me.tearsmilk.trophyfy.trophy.TrophyItemFactory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Iterator;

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
        if (!plugin.hunt().itemMode()) {
            return;
        }
        if (!items().isTrophy(event.getItem().getItemStack())) {
            return;
        }
        if (!(event.getEntity() instanceof Player)) {
            event.setCancelled(true); // mobs may not carry the trophy
            return;
        }
        if (!plugin.hunt().isRunning()) {
            return;
        }
        plugin.hunt().onTrophyPickedUp((Player) event.getEntity());
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!plugin.hunt().itemMode()) {
            return;
        }
        if (!items().isTrophy(event.getItemDrop().getItemStack())) {
            return;
        }
        Player player = event.getPlayer();
        plugin.hunt().decorateDroppedTrophy(event.getItemDrop());
        plugin.hunt().onTrophyReleased(player.getUniqueId());
        plugin.hunt().broadcast(plugin.messages().line("trophy.dropped", "player", player.getName()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.hunt().itemMode()) {
            return;
        }
        Player victim = event.getEntity();
        int count = 0;

        // Trophies that would normally drop (keepInventory off).
        Iterator<ItemStack> it = event.getDrops().iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            if (items().isTrophy(stack)) {
                count += Math.max(1, stack.getAmount());
                it.remove();
            }
        }
        // Trophies retained in the inventory (keepInventory on): force them out.
        if (event.getKeepInventory()) {
            ItemStack[] contents = victim.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) {
                if (items().isTrophy(contents[i])) {
                    count += Math.max(1, contents[i].getAmount());
                    victim.getInventory().setItem(i, null);
                }
            }
        }
        if (count > 0) {
            for (int i = 0; i < count; i++) {
                plugin.hunt().decorateDroppedTrophy(
                        victim.getWorld().dropItem(victim.getLocation(), items().create()));
            }
            plugin.hunt().onTrophyReleased(victim.getUniqueId());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent event) {
        if (plugin.config().preventDespawn && items().isTrophy(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** Stop players stashing the trophy in a chest / ender chest to hide or bank it. */
    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!plugin.hunt().itemMode()) {
            return;
        }
        InventoryType top = event.getView().getTopInventory().getType();
        if (top == InventoryType.CRAFTING || top == InventoryType.PLAYER) {
            return; // just the player's own inventory is open
        }
        if (items().isTrophy(event.getCurrentItem()) || items().isTrophy(event.getCursor())) {
            event.setCancelled(true);
        }
    }
}
