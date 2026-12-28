package me.tearsmilk.systematic.trade;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.trade.TradeService.Session;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Clicks in the window, and everything that ends a trade. Registered before the listeners of the pebbles. */
public final class TradeListener implements Listener {

    private final SystematicPlugin plugin;
    private final TradeService service;
    private final Requests requests;

    public TradeListener(SystematicPlugin plugin, TradeService service, Requests requests) {
        this.plugin = plugin;
        this.service = service;
        this.requests = requests;
    }

    /** The trade whose window this is for him. */
    private Session of(Player p, Inventory top) {
        Session s = service.session(p);
        return s != null && top.equals(s.windows[s.side(p)]) ? s : null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || of(p, e.getView().getTopInventory()) == null) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() == null) {
            return;
        }
        Session s = service.session(p);
        int raw = e.getRawSlot();
        int slot = e.getSlot();
        ClickType type = e.getClick();
        ItemStack item = e.getCurrentItem() == null ? null : e.getCurrentItem().clone();
        plugin.sched().globalLater(() -> { // not inside of the event
            if (service.session(p) == s && s.typing[s.side(p)] == 0) {
                s.window().click(s, p, raw, slot, type, item);
            }
        }, 1);
    }

    /** Whatever another plugin thinks of it. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClickLater(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && of(p, e.getView().getTopInventory()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player p && of(p, e.getView().getTopInventory()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) {
            Session s = of(p, e.getInventory());
            if (s != null && s.typing[s.side(p)] == 0) {
                s.windows[s.side(p)] = null; // it is closing already
                service.cancel(s, "trade.cancelled");
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        Session s = service.session(p);
        if (s != null && s.typing[s.side(p)] != 0) {
            e.setCancelled(true);
            String text = e.getMessage().trim();
            plugin.sched().globalLater(() -> {
                if (service.session(p) == s) {
                    s.window().typed(s, p, text);
                }
            }, 1);
        }
    }

    /** Before the pebbles he carries fall to the ground: those of the trade are with him again by then. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        Session s = service.session(p);
        if (s != null) {
            s.windows[s.side(p)] = null;
            service.cancel(s, "trade.cancelled");
        }
        requests.forget(p.getUniqueId());
    }

    /** What was in the window falls with the rest: nobody saves his things by putting them there. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().addAll(service.death(e.getPlayer(), e.getKeepInventory()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Session s = service.session(e.getPlayer());
        if (s != null && e.getCause() != PlayerTeleportEvent.TeleportCause.DISMOUNT && e.getCause() != PlayerTeleportEvent.TeleportCause.EXIT_BED) {
            service.cancel(s, "trade.cancelled");
        }
    }

    /** Before anything else changes his inventory. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        service.join(e.getPlayer());
    }
}
