package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryInteractEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Opens the menus of buttons, routes their clicks and reads a line typed into the chat. */
final class MenuListener implements Listener {

    /** Milliseconds. A double click is quicker than this, two clicks on purpose are not. */
    private static final long QUIET = 250;

    private final SkillsFyPlugin plugin;
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();
    private final Map<UUID, Consumer<String>> asked = new ConcurrentHashMap<>();

    MenuListener(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** On the thread of the player, outside of an inventory event. */
    void open(Player player, Menu menu) {
        asked.remove(player.getUniqueId());
        Menu old = open.get(player.getUniqueId());
        if (old != null && old.key.equals(menu.key) && old.size() == menu.size()) {
            old.inventory.setContents(menu.inventory.getContents());
            old.clicks.clear();
            old.clicks.putAll(menu.clicks);
            old.used = false;
            old.quietUntil = System.currentTimeMillis() + QUIET;
        } else if (player.openInventory(menu.inventory) != null) { // closes the one before
            open.put(player.getUniqueId(), menu);
        }
    }

    /** Whether he still looks at this window; an answer that comes later must not open it again. */
    boolean sees(Player player, String key) {
        Menu menu = open.get(player.getUniqueId());
        return menu != null && menu.key.equals(key);
    }

    /** Closes the window and hands the next chat line of the player over, on his thread. "-" cancels. */
    void ask(Player player, String text, Consumer<String> answer) {
        player.closeInventory();
        asked.put(player.getUniqueId(), answer);
        plugin.messages().send(player, text);
        plugin.sched().entityLater(player, () -> {
            if (asked.remove(player.getUniqueId(), answer)) {
                plugin.messages().send(player, "gui.ask.late");
            }
        }, 20L * 60);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        Consumer<String> answer = asked.remove(player.getUniqueId());
        if (answer == null) {
            return;
        }
        event.setCancelled(true);
        String text = event.getMessage().trim();
        plugin.sched().entity(player, () -> {
            if (text.isEmpty() || text.equals("-")) {
                plugin.messages().send(player, "gui.ask.cancelled");
            } else {
                answer.accept(text);
            }
        });
    }

    /** The open menu, also one whose session was lost: that one has no buttons any more. */
    private Menu menu(InventoryInteractEvent event) {
        Menu menu = open.get(event.getWhoClicked().getUniqueId());
        if (menu != null && menu.inventory.equals(event.getInventory())) {
            return menu;
        }
        Inventory top = event.getInventory();
        return top.getLocation() == null && top.getHolder() instanceof Menu ? new Menu() : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Menu menu = menu(event);
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        ClickType type = event.getClick();
        if (menu.inventory == null || event.getRawSlot() < 0 || type != ClickType.LEFT && type != ClickType.RIGHT && !type.isShiftClick()) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        Menu.Click click = event.getRawSlot() < menu.size() ? menu.clicks.get(event.getRawSlot()) : null;
        if (click != null) {
            // Windows may not be opened inside of a click event.
            plugin.sched().entity(player, () -> {
                // One action per drawn menu: every action draws it again, so a double click cannot act twice on the old one.
                if (open.get(player.getUniqueId()) == menu && !menu.used && System.currentTimeMillis() >= menu.quietUntil) {
                    menu.used = true;
                    try {
                        click.on(player, type);
                    } catch (RuntimeException | LinkageError e) {
                        menu.used = false; // the other buttons go on working
                        plugin.trouble("Menu button of " + player.getName(), e);
                    }
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (menu(event) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Menu menu = open.get(event.getPlayer().getUniqueId());
        if (menu != null && menu.inventory.equals(event.getInventory())) {
            open.remove(event.getPlayer().getUniqueId(), menu);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
        asked.remove(event.getPlayer().getUniqueId());
    }

    /** A menu left open without its plugin would let its items be taken. */
    void disable() {
        for (UUID id : new ArrayList<>(open.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            Menu menu = open.remove(id);
            try {
                if (p != null && plugin.sched().owns(p)) {
                    p.closeInventory();
                }
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("Closing the menu of " + p.getName(), e);
            } finally {
                menu.inventory.clear();
            }
        }
    }
}
