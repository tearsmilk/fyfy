package me.tearsmilk.chestfy.gui;

import me.tearsmilk.chestfy.ChestFyPlugin;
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
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Opens menus, routes clicks and reads values typed into the chat. */
public final class MenuListener implements Listener {

    /** A question somebody forgot about must not swallow a chat line half an hour later. */
    private static final class Prompt {
        static final long LIFETIME = 60_000_000_000L;
        final long asked = System.nanoTime();
        final Consumer<String> answer;

        Prompt(Consumer<String> answer) {
            this.answer = answer;
        }
    }

    private final ChestFyPlugin plugin;
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();
    private final Map<UUID, Prompt> prompts = new ConcurrentHashMap<>();

    public MenuListener(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Must run on the player's thread and outside of an inventory event. */
    public void open(Player player, Menu menu) {
        player.openInventory(menu.inventory); // closes the previous one first
        open.put(player.getUniqueId(), menu);
    }

    /** Close the menu and hand the next chat line of the player to the consumer, on the player's thread. */
    public void ask(Player player, String messagePath, Consumer<String> answer) {
        player.closeInventory();
        prompts.put(player.getUniqueId(), new Prompt(answer));
        plugin.messages().send(player, messagePath);
    }

    private Menu menu(UUID id, Inventory inventory) {
        Menu m = open.get(id);
        return m != null && m.inventory.equals(inventory) ? m : null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Prompt prompt = prompts.remove(event.getPlayer().getUniqueId());
        if (prompt != null && System.nanoTime() - prompt.asked < Prompt.LIFETIME) {
            event.setCancelled(true);
            plugin.sched().entity(event.getPlayer(), () -> prompt.answer.accept(event.getMessage().trim()));
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Menu menu = menu(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (menu == null) {
            return;
        }
        boolean top = menu.inventory.equals(event.getClickedInventory());
        ClickType type = event.getClick();
        Player player = (Player) event.getWhoClicked();
        ItemStack cursor = event.getCursor();
        boolean holding = cursor != null && cursor.getType() != Material.AIR;
        // With an editor open, plain clicks in the own inventory stay normal: that is how a block gets onto the cursor.
        if (!top && menu.offer != null && (type == ClickType.LEFT || type == ClickType.RIGHT)) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() == null) {
            return;
        }
        if (menu.offer != null) {
            ItemStack given = top && holding ? cursor.clone() : !top && type.isShiftClick() ? event.getCurrentItem() : null;
            if (given != null && given.getType() != Material.AIR) {
                ItemStack copy = given.clone();
                later(player, menu, () -> menu.offer.on(player, copy, type));
                return;
            }
        }
        Menu.Click click = top ? menu.clicks.get(event.getSlot()) : null;
        if (click != null) {
            later(player, menu, () -> click.on(player, type));
        }
    }

    /** Opening or closing inventories inside a click event is not safe. */
    private void later(Player player, Menu menu, Runnable task) {
        plugin.sched().entity(player, () -> {
            if (open.get(player.getUniqueId()) == menu) {
                task.run();
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        Menu menu = menu(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (menu != null) {
            for (int slot : event.getRawSlots()) {
                if (slot < menu.size()) {
                    event.setCancelled(true);
                    return;
                }
            }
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
        prompts.remove(event.getPlayer().getUniqueId());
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
