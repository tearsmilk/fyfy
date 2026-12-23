package me.tearsmilk.volcanofy.gui;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Opens menus and routes clicks. */
public final class MenuListener implements Listener {

    private final VolcanoFyPlugin plugin;
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();

    public MenuListener(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Must run on the player's thread and outside of an inventory event. */
    public void open(Player player, Menu menu) {
        player.openInventory(menu.inventory); // closes the previous one first
        open.put(player.getUniqueId(), menu);
    }

    /** The player still looks at this menu. */
    public boolean shows(Player player, Menu menu) {
        return open.get(player.getUniqueId()) == menu;
    }

    private Menu menu(UUID id, Inventory inventory) {
        Menu m = open.get(id);
        return m != null && m.inventory.equals(inventory) ? m : null;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        Menu menu = menu(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        boolean top = menu.inventory.equals(event.getClickedInventory());
        ClickType type = event.getClick();
        ItemStack own = !top && menu.pick != null && event.getCurrentItem() != null && event.getCurrentItem().getType() != Material.AIR
                ? event.getCurrentItem().clone() : null;
        Menu.Click click = top ? menu.clicks.get(event.getSlot()) : own == null ? null : (p, c) -> menu.pick.on(p, own);
        if (click != null && (type == ClickType.LEFT || type == ClickType.RIGHT || type.isShiftClick())) {
            Player player = (Player) event.getWhoClicked();
            // Opening or closing inventories inside a click event is not safe.
            plugin.sched().entity(player, () -> {
                // One action per drawn menu: every action draws it again, so a double click cannot act twice on the old one.
                if (open.get(player.getUniqueId()) == menu && !menu.used) {
                    menu.used = true;
                    click.on(player, type);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.LOW)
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
