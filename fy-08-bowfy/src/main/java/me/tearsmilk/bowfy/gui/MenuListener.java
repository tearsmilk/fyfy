package me.tearsmilk.bowfy.gui;

import me.tearsmilk.bowfy.BowFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Opens menus and routes clicks. */
public final class MenuListener implements Listener {

    private final BowFyPlugin plugin;
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();

    public MenuListener(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Must run on the player's thread and outside of an inventory event. */
    public void open(Player player, Menu menu) {
        player.openInventory(menu.inventory); // closes the previous one first
        open.put(player.getUniqueId(), menu);
    }

    private Menu menu(UUID id, Inventory inventory) {
        Menu m = open.get(id);
        return m != null && m.inventory.equals(inventory) ? m : null;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Menu menu = menu(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (menu == null) {
            return;
        }
        event.setCancelled(true); // also shift-clicks and number keys from the player's own inventory
        if (!menu.inventory.equals(event.getClickedInventory()) || !event.getClick().isLeftClick() && !event.getClick().isRightClick()) {
            return;
        }
        Menu.Click click = menu.clicks.get(event.getSlot());
        if (click != null) {
            Player player = (Player) event.getWhoClicked();
            // Opening or closing inventories inside a click event is not safe.
            plugin.sched().entity(player, () -> {
                if (open.get(player.getUniqueId()) == menu) {
                    click.on(player, event.getClick());
                }
            });
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (menu(event.getWhoClicked().getUniqueId(), event.getInventory()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (menu(event.getPlayer().getUniqueId(), event.getInventory()) != null) {
            open.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    /** A menu left open without its plugin would let its items be taken. */
    public void closeAll(boolean disabling) {
        for (UUID id : new ArrayList<>(open.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            if (disabling) {
                try {
                    p.closeInventory();
                } catch (RuntimeException e) {
                    // Folia during shutdown: the player is being disconnected anyway
                }
            } else {
                plugin.sched().entity(p, p::closeInventory);
            }
        }
        if (disabling) {
            open.clear();
        }
    }
}
