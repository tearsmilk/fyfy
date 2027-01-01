package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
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

    private final EnchantFyPlugin plugin;
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();

    public MenuListener(EnchantFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** On the thread of the player and outside of an inventory event. */
    public void open(Player player, Menu menu) {
        menu.draw();
        player.openInventory(menu.inventory); // closes the previous one first
        open.put(player.getUniqueId(), menu);
    }

    private Menu menu(UUID id, Inventory inventory) {
        Menu m = open.get(id);
        return m != null && m.inventory.equals(inventory) ? m : null;
    }

    /** Every second: the countdowns. Every player at his own tick, so that many open menus are not one long tick. */
    public void refresh() {
        open.forEach((id, menu) -> {
            Player p = menu.live ? Bukkit.getPlayer(id) : null;
            if (p != null) {
                plugin.sched().entityLater(p, () -> {
                    if (open.get(id) == menu && System.nanoTime() - menu.drawn > 700_000_000L) { // a click has just done it
                        menu.draw();
                    }
                }, 1L + Math.floorMod(id.hashCode(), 20));
            }
        });
    }

    private boolean soon;

    /** What the open menus show is different: they are drawn anew in the next moment, however often this is said. */
    public void redrawSoon() {
        if (!soon) {
            soon = true;
            plugin.sched().globalLater(() -> {
                soon = false;
                for (Map.Entry<UUID, Menu> e : new java.util.HashMap<>(open).entrySet()) {
                    if (e.getValue().live && Bukkit.getPlayer(e.getKey()) != null) {
                        e.getValue().draw();
                    }
                }
            }, 4L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        Menu menu = menu(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() == null) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        ClickType type = event.getClick();
        if (!menu.inventory.equals(event.getClickedInventory())) {
            ItemStack item = event.getCurrentItem();
            if (menu.offer != null && item != null && item.getType() != Material.AIR) {
                ItemStack copy = item.clone();
                later(player, menu, () -> menu.offer.on(player, copy));
            }
            return;
        }
        // a number key or a throw is not meant as a button, and DOUBLE_CLICK comes on top of two normal clicks
        boolean button = type == ClickType.LEFT || type == ClickType.RIGHT || type.isShiftClick();
        Menu.Click click = button ? menu.clicks.get(event.getSlot()) : null;
        if (click != null) {
            later(player, menu, () -> click.on(player, type));
        }
    }

    /** Not inside of the event: a click may open another menu. The click does what the player saw, also when the menu is drawn anew meanwhile. */
    private void later(Player player, Menu menu, Runnable task) {
        plugin.sched().entity(player, () -> {
            if (open.get(player.getUniqueId()) != menu) {
                return;
            }
            task.run();
            if (open.get(player.getUniqueId()) == menu) {
                menu.draw();
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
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
