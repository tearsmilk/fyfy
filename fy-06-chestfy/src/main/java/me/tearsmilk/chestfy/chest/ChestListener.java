package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;

/** Server events: opening by block, everything done inside the menu, joining and leaving. */
public final class ChestListener implements Listener {

    private final ChestFyPlugin plugin;
    private final ClickEngine engine;

    public ChestListener(ChestFyPlugin plugin) {
        this.plugin = plugin;
        this.engine = new ClickEngine(plugin);
    }

    private Session session(Player player, InventoryEvent event) {
        Session s = plugin.sessions().of(player);
        return s != null && event.getInventory().equals(s.inventory) ? s : null;
    }

    // ---- inside the menu -----------------------------------------------------------------------

    /** HIGHEST: a click another plugin has forbidden (login, combat) does nothing here either. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        Session s = session(player, event);
        if (s == null || event.isCancelled()) {
            return;
        }
        ClickType type = event.getClick();
        int raw = event.getRawSlot();
        int size = s.pageSize() + 9;
        if (event.getClickedInventory() == null) {
            return; // outside of the window: the game throws the cursor item
        }
        if (raw >= size) {
            boolean own = event.getClickedInventory() instanceof PlayerInventory;
            if (type == ClickType.SHIFT_LEFT || type == ClickType.SHIFT_RIGHT) {
                event.setCancelled(true);
                if (own) {
                    engine.deposit(s, event.getSlot());
                }
            } else if (type == ClickType.DOUBLE_CLICK) {
                event.setCancelled(true);
                engine.collect(s);
            } else {
                return; // stays inside the own inventory: the game does it
            }
        } else {
            event.setCancelled(true);
            if (raw < 0) {
                return;
            }
            if (raw < s.pageSize()) {
                engine.top(s, raw, type, event.getHotbarButton());
            } else if (type != ClickType.DOUBLE_CLICK) { // comes on top of the second single click
                plugin.chestMenu().clickButton(s, raw - s.pageSize(), type);
            }
        }
        sync(s);
    }

    /** Whatever other plugins did meanwhile, the game itself must never act on the menu. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void guardClick(InventoryClickEvent event) {
        Session s = session((Player) event.getWhoClicked(), event);
        if (s != null && !event.isCancelled()) {
            ClickType type = event.getClick();
            if (event.getClickedInventory() != null && (event.getRawSlot() < s.pageSize() + 9
                    || type.isShiftClick() || type == ClickType.DOUBLE_CLICK)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        Player player = (Player) event.getWhoClicked();
        Session s = session(player, event);
        if (s == null || event.isCancelled() || !touchesMenu(s, event)) {
            return;
        }
        event.setCancelled(true);
        List<Integer> slots = new ArrayList<>(event.getRawSlots());
        boolean single = event.getType() == DragType.SINGLE;
        plugin.sched().entity(player, () -> {
            if (event.getInventory().equals(s.inventory) && plugin.sessions().of(player) == s) {
                engine.drag(s, slots, single);
                player.updateInventory();
            }
        }, () -> { });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void guardDrag(InventoryDragEvent event) {
        Session s = session((Player) event.getWhoClicked(), event);
        if (s != null && !event.isCancelled() && touchesMenu(s, event)) {
            event.setCancelled(true);
        }
    }

    private static boolean touchesMenu(Session s, InventoryDragEvent event) {
        for (int slot : event.getRawSlots()) {
            if (slot < s.pageSize() + 9) {
                return true;
            }
        }
        return false;
    }

    /** The client has drawn its own guess of the click; send the truth once per tick. */
    private void sync(Session s) {
        if (!s.stale) {
            s.stale = true;
            plugin.sched().entity(s.viewer, () -> {
                s.stale = false;
                if (plugin.sessions().of(s.viewer) == s) {
                    s.viewer.updateInventory();
                }
            }, () -> { });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        plugin.sessions().closed((Player) event.getPlayer(), event.getInventory());
    }

    /**
     * Some servers lose the cursor item of a dying player together with the closed window.
     * ignoreCancelled: on Paper a death may be cancelled, then nothing is dropped and the item must stay.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        ItemStack cursor = player.getItemOnCursor();
        if (plugin.sessions().of(player) == null || Storage.isEmpty(cursor)) {
            return;
        }
        if (event.getKeepInventory()) {
            ClickEngine.returnCursor(player);
        } else {
            event.getDrops().add(cursor.clone());
            player.setItemOnCursor(null);
        }
    }

    // ---- opening ----------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlock(PlayerInteractEvent event) {
        if (!plugin.settings().openBlock || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || event.getClickedBlock().getType() != Material.ENDER_CHEST || event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        if (player.isSneaking() && (holds(player.getInventory().getItemInMainHand().getType())
                || holds(player.getInventory().getItemInOffHand().getType()))) {
            return; // placing a block against the chest
        }
        if (event.getClickedBlock().getRelative(0, 1, 0).getType().isOccluding()) {
            return; // covered: the game keeps it shut
        }
        if (vanillaInstead(player)) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            openOwn(player);
        }
    }

    private static boolean holds(Material type) {
        return !type.isAir();
    }

    /** Commands of other plugins open the vanilla chest directly; it is empty after the import. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVanilla(InventoryOpenEvent event) {
        Player player = (Player) event.getPlayer();
        if (plugin.settings().replaceVanilla && event.getInventory().getType() == InventoryType.ENDER_CHEST
                && event.getInventory().equals(player.getEnderChest()) && !vanillaInstead(player)) {
            event.setCancelled(true);
            plugin.sched().entity(player, () -> openOwn(player), () -> { });
        }
    }

    private boolean vanillaInstead(Player player) {
        return plugin.settings().vanillaWithoutPermission && !player.hasPermission("chestfy.use");
    }

    private void openOwn(Player player) {
        if (!player.hasPermission("chestfy.use")) {
            plugin.messages().send(player, "general.no-permission");
            return;
        }
        plugin.sessions().open(player, player.getUniqueId(), 0);
    }

    // ---- joining and leaving --------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.sessions().join(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        plugin.sessions().quit(event.getPlayer());
    }
}
