package me.tearsmilk.systematic.pebble;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BundleContents;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.chest.SpecialChest;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Allay;
import org.bukkit.entity.CopperGolem;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Keeps pebbles out of every place that {@link Places} does not name. Nothing here ever deletes one. */
public final class PlacesListener implements Listener {

    private final SystematicPlugin plugin;
    private final Pebble pebble;
    private final SpecialChest chest;
    private final Map<UUID, Long> told = new HashMap<>();

    public PlacesListener(SystematicPlugin plugin, Pebble pebble, SpecialChest chest) {
        this.plugin = plugin;
        this.chest = chest;
        this.pebble = pebble;
    }

    private boolean on() {
        return plugin.pebbles().isReady();
    }

    private static boolean admin(Player p) {
        return p.hasPermission("systematic.admin");
    }

    private void refuse(Cancellable event, Player p) {
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        if (now - told.getOrDefault(p.getUniqueId(), 0L) > 1000) {
            told.put(p.getUniqueId(), now);
            p.sendActionBar(Pebble.component(plugin.messages().raw(Places.plain(p.getOpenInventory().getTopInventory()) ? "pebble.special-only" : "pebble.not-here", "")));
        }
    }

    /** The line above the hotbar still belongs to a refusal. */
    boolean saysSomething(Player p) {
        return System.currentTimeMillis() - told.getOrDefault(p.getUniqueId(), 0L) < 2000;
    }

    // ---------------------------------------------------------------- hands in an inventory

    private static boolean bundle(ItemStack item) {
        return item != null && item.hasData(DataComponentTypes.BUNDLE_CONTENTS);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!on() || !(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        ItemStack in = e.getCurrentItem();
        ItemStack hand = e.getCursor();
        boolean lies = Pebble.is(in);
        boolean held = Pebble.is(hand);
        if (e instanceof InventoryCreativeEvent) {
            // the game of the player says what is in the slot: he could make as many as he likes, or lose one that is refused elsewhere
            if ((lies || held) && !admin(p)) {
                refuse(e, p);
            }
            return;
        }
        if (held && bundle(in) || lies && bundle(hand) || lies && e.getAction() == InventoryAction.CLONE_STACK && !admin(p)) {
            refuse(e, p);
            return;
        }
        Inventory top = e.getView().getTopInventory();
        if (e.getClickedInventory() == null || Places.allowed(top)) {
            return;
        }
        // a crafter says it has one slot more than its window: the first one of the player then looks like one of the crafter
        boolean goes = lies && e.isShiftClick() && (e.getRawSlot() >= top.getSize() || !Pebble.is(top.getItem(e.getRawSlot())));
        if (!goes && e.getRawSlot() < top.getSize()) {
            boolean comes = held && e.getAction() != InventoryAction.COLLECT_TO_CURSOR
                    || e.getClick() == ClickType.NUMBER_KEY && Pebble.is(p.getInventory().getItem(e.getHotbarButton()))
                    || e.getClick() == ClickType.SWAP_OFFHAND && Pebble.is(p.getInventory().getItemInOffHand());
            if (comes) {
                refuse(e, p);
            }
        } else if (goes && top.getType() != InventoryType.CRAFTING) { // in his own inventory it goes from one half to the other
            refuse(e, p);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (on() && Pebble.is(e.getOldCursor()) && e.getWhoClicked() instanceof Player p && !Places.allowed(top) && e.getRawSlots().stream().anyMatch(s -> s < top.getSize())) {
            refuse(e, p);
        }
    }

    // ---------------------------------------------------------------- without hands

    /** Hoppers do not even take them out of a chest. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent e) {
        if (Pebble.is(e.getItem()) && on()) {
            e.setCancelled(true);
            if (e.getDestination().getType() == InventoryType.HOPPER && Places.chest(e.getSource())) {
                next(e);
            }
        }
    }

    /** The hopper would stop at the pebbles and never come to what lies behind them. It takes that now. */
    private static void next(InventoryMoveItemEvent e) {
        Inventory from = e.getSource();
        for (int i = 0; i < from.getSize(); i++) {
            ItemStack item = from.getItem(i);
            if (item == null || item.isEmpty() || Pebble.is(item)) {
                continue;
            }
            ItemStack some = item.asQuantity(Math.min(e.getItem().getAmount(), item.getAmount()));
            InventoryMoveItemEvent move = new InventoryMoveItemEvent(from, some.clone(), e.getDestination(), false);
            if (!move.callEvent()) { // a protection, for example
                return;
            }
            int left = e.getDestination().addItem(some.clone()).values().stream().mapToInt(ItemStack::getAmount).sum();
            if (left < some.getAmount()) {
                item.setAmount(item.getAmount() - some.getAmount() + left);
                from.setItem(i, item.isEmpty() ? null : item);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (Pebble.is(e.getItem().getItemStack()) && on()) {
            e.setCancelled(true);
        }
    }

    /** Allays, foxes, piglins, zombies... */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        ItemStack item = e.getItem().getItemStack();
        if (!Pebble.is(item) || !on()) {
            return;
        }
        if (e.getEntity() instanceof Player) {
            ItemStack fresh = pebble.fresh(item);
            if (fresh != item) {
                e.getItem().setItemStack(fresh);
            }
        } else {
            e.setCancelled(true);
        }
    }

    /** A copper golem carries things from chest to chest: it does not go to one with pebbles in it. */
    @EventHandler(ignoreCancelled = true)
    public void onGolem(ItemTransportingEntityValidateTargetEvent e) {
        if (on() && e.getBlock().getState(false) instanceof Container c && has(c.getInventory())) {
            e.setAllowed(false);
        }
    }

    /** One that lies in a dispenser from before comes out as an item. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (Pebble.is(e.getItem()) && e.getBlock().getType() == Material.DISPENSER && on()) {
            e.setCancelled(true); // it would try to build with it; whoever opens the dispenser gets it
        }
    }

    // ---------------------------------------------------------------- hands in the world

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (Pebble.is(e.getItemInHand()) && on()) {
            refuse(e, e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent e) {
        if (!on() || e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player p = e.getPlayer();
        Block at = e.getClickedBlock();
        boolean shelf = at.getType().name().endsWith("_SHELF");
        if (shelf && at.getBlockData() instanceof Powerable s && s.isPowered()) { // it changes places with the whole hotbar
            for (int i = 0; i < 9; i++) {
                if (Pebble.is(p.getInventory().getItem(i))) {
                    refuse(e, p);
                    return;
                }
            }
        }
        if (Pebble.is(e.getItem())) {
            if (shelf || at.getType() == Material.DECORATED_POT) {
                refuse(e, p);
            }
            e.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrame(PlayerItemFrameChangeEvent e) {
        if (e.getAction() == PlayerItemFrameChangeEvent.ItemFrameChangeAction.PLACE && Pebble.is(e.getItemStack()) && on()) {
            refuse(e, e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        if (Pebble.is(e.getPlayerItem()) && on()) {
            refuse(e, e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent e) {
        if ((e.getRightClicked() instanceof Allay || e.getRightClicked() instanceof CopperGolem) && Pebble.is(e.getPlayer().getInventory().getItem(e.getHand())) && on()) {
            refuse(e, e.getPlayer());
        }
    }

    /** "/ah sell" of another plugin takes what is in the hand. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!on() || !Pebble.is(p.getInventory().getItemInMainHand()) && !Pebble.is(p.getInventory().getItemInOffHand())) {
            return;
        }
        String said = e.getMessage().substring(1).toLowerCase(Locale.ROOT).trim() + " ";
        said = said.replaceFirst("^[a-z0-9_-]+:", "");
        for (String one : plugin.pebbles().settings().getStringList("blocked-commands")) {
            if (said.startsWith(one.toLowerCase(Locale.ROOT).trim() + " ")) {
                e.setCancelled(true);
                plugin.messages().send(p, "pebble.not-here");
                return;
            }
        }
    }

    // ---------------------------------------------------------------- what is there already

    static boolean has(Inventory inv) {
        for (ItemStack item : inv.getContents()) {
            if (Pebble.is(item)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (on() && e.getPlayer() instanceof Player p) {
            look(e.getInventory(), p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (on() && e.getPlayer() instanceof Player p) {
            look(e.getInventory(), p);
            home(e.getInventory(), p);
            tidy(p);
        }
    }

    /** What he has in his hand or on the crafting table would be thrown when there is no room, and thrown ones vanish. */
    private void home(Inventory top, Player p) {
        int n = 0;
        ItemStack hand = p.getItemOnCursor();
        if (Pebble.is(hand)) {
            n = hand.getAmount();
            p.setItemOnCursor(null);
        }
        if (Places.table(top)) {
            for (int i = 1; i < top.getSize(); i++) { // 0 is the result
                ItemStack item = top.getItem(i);
                if (Pebble.is(item)) {
                    n += item.getAmount();
                    top.setItem(i, null);
                }
            }
        }
        if (n > 0) {
            plugin.pebbles().carry().drop(p, n);
        }
    }

    /** Throwing them away is forbidden. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onThrow(PlayerDropItemEvent e) {
        ItemStack item = e.getItemDrop().getItemStack();
        Player p = e.getPlayer();
        if (!Pebble.is(item) || !on() || p.isDead()) { // what a plugin adds to the drops of a death, the game lets him "throw"
            return;
        }
        if (plugin.pebbles().settings().getString("throw", "vanish").equalsIgnoreCase("cancel")) {
            e.setCancelled(true);
            plugin.messages().send(p, "pebble.throw-cancel");
            return;
        }
        int n = item.getAmount();
        e.getItemDrop().remove();
        plugin.messages().send(p, "pebble.thrown", "count", String.valueOf(n));
        plugin.pebbles().exchange().thrown(p, n);
    }

    /** Pebbles in a wrong place (old worlds, other plugins) go to who opens it; in a right one they get the present look. */
    private void look(Inventory inv, Player p) {
        boolean wrong = Places.wrong(inv);
        if (!wrong && !Places.chest(inv)) {
            return;
        }
        int out = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!Pebble.is(item)) {
                continue;
            }
            if (wrong) {
                out += item.getAmount();
                inv.setItem(i, null);
            } else if (pebble.fresh(item) != item) {
                inv.setItem(i, pebble.fresh(item));
            }
        }
        returned(p, out, inv.getType().name());
    }

    private void returned(Player p, int n, String where) {
        if (n > 0) {
            plugin.getLogger().warning(n + " pebbles were in a place where they may not be (" + where + ", " + p.getLocation().getBlockX() + " " + p.getLocation().getBlockY() + " "
                    + p.getLocation().getBlockZ() + "), " + p.getName() + " has them now");
            plugin.messages().send(p, "pebble.returned", "count", String.valueOf(n));
            plugin.pebbles().carry().drop(p, n);
        }
    }

    /** The present look for what he carries, and nothing inside of bundles and boxes. */
    public void tidy(Player p) {
        Inventory inv = p.getInventory();
        int out = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null) {
                continue;
            }
            ItemStack next = chest.fresh(pebble.fresh(item));
            BundleContents bag = item.getData(DataComponentTypes.BUNDLE_CONTENTS);
            ItemContainerContents crate = item.getData(DataComponentTypes.CONTAINER);
            List<ItemStack> inside = bag != null ? bag.contents() : crate != null ? crate.contents() : List.of();
            int found = inside.stream().filter(Pebble::is).mapToInt(ItemStack::getAmount).sum();
            if (found > 0) {
                out += found;
                next = item.clone();
                List<ItemStack> rest = new ArrayList<>(inside);
                if (bag != null) {
                    rest.removeIf(Pebble::is);
                    next.setData(DataComponentTypes.BUNDLE_CONTENTS, BundleContents.bundleContents(rest));
                } else {
                    rest.replaceAll(x -> Pebble.is(x) ? ItemStack.empty() : x);
                    next.setData(DataComponentTypes.CONTAINER, ItemContainerContents.containerContents(rest));
                }
            }
            if (next != item) {
                inv.setItem(i, next);
            }
        }
        returned(p, out, "inside of an item");
    }

    public void left(UUID who) {
        told.remove(who);
    }
}
