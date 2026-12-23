package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Every inventory action that touches the storage, done by hand. The server's own handling is
 * always cancelled, because it would work on the picture in the menu. Each action looks at the
 * live storage and moves items under its lock on the player's thread, so two viewers, even on
 * different Folia regions, can never take the same item.
 */
final class ClickEngine {

    private final ChestFyPlugin plugin;

    ClickEngine(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- helpers ---------------------------------------------------------------------------

    private static boolean empty(ItemStack item) {
        return Storage.isEmpty(item);
    }

    private static int max(ItemStack item) {
        return Math.max(1, item.getMaxStackSize());
    }

    private static ItemStack amount(ItemStack item, int amount) {
        if (amount <= 0) {
            return null;
        }
        ItemStack copy = item.clone();
        copy.setAmount(amount);
        return copy;
    }

    /** Whether new items may enter this storage slot at all. */
    private boolean usable(Session s, int slot) {
        return slot >= 0 && slot < plugin.slots().capacity(s.storage);
    }

    /** Whether this item may be stored; the player is told why not when the action is over. */
    private boolean allowed(Session s, ItemStack item) {
        String refusal = plugin.rules().denyItem(s.viewer, item);
        if (refusal != null) {
            s.refusal = refusal;
        }
        return refusal == null;
    }

    /** Put into the inventory like the game does: similar stacks first, hotbar from the right. Returns what did not fit. */
    private static int give(Player player, ItemStack item) {
        PlayerInventory inv = player.getInventory();
        int left = item.getAmount();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 36 && left > 0; i++) {
                int slot = i < 9 ? 8 - i : 44 - i;
                ItemStack there = inv.getItem(slot);
                if (pass == 0 && !empty(there) && there.isSimilar(item) && there.getAmount() < max(item)) {
                    int n = Math.min(left, max(item) - there.getAmount());
                    inv.setItem(slot, amount(there, there.getAmount() + n));
                    left -= n;
                } else if (pass == 1 && empty(there)) {
                    int n = Math.min(left, max(item));
                    inv.setItem(slot, amount(item, n));
                    left -= n;
                }
            }
        }
        return left;
    }

    /** Move the item on the cursor into the inventory; what does not fit stays for the server to drop. */
    static void returnCursor(Player player) {
        ItemStack cursor = player.getItemOnCursor();
        if (!empty(cursor)) {
            cursor = cursor.clone();
            player.setItemOnCursor(amount(cursor, give(player, cursor)));
        }
    }

    static void giveOrDrop(Player player, ItemStack item) {
        int left = give(player, item);
        if (left > 0) {
            player.getWorld().dropItem(player.getLocation(), amount(item, left));
        }
    }

    // ---- the menu -----------------------------------------------------------------------------

    /**
     * A click on a storage slot of the menu.
     *
     * @param hotbar the number key, or -1
     */
    void top(Session s, int index, ClickType type, int hotbar) {
        Player p = s.viewer;
        Storage storage = s.storage;
        int slot = s.shown[index];
        ItemStack dropped = null;
        synchronized (storage) {
            s.touched = true;
            // The player clicked on something that is not there any more: only show the new state.
            boolean moved = slot != Session.NONE && s.stamps[index] != storage.stamp(slot);
            if (moved) {
                type = ClickType.UNKNOWN;
            }
            ItemStack item = slot == Session.NONE ? null : storage.get(slot);
            boolean usable = usable(s, slot);
            if (item == null && slot != Session.NONE && !usable && !moved && type != ClickType.DOUBLE_CLICK) {
                plugin.chestMenu().clickLocked(s, slot, type);
                return;
            }
            ItemStack cursor = p.getItemOnCursor();
            switch (type) {
                case LEFT:
                case RIGHT:
                    if (slot != Session.NONE) {
                        plain(s, slot, item, cursor, usable, type == ClickType.RIGHT);
                    }
                    break;
                case SHIFT_LEFT:
                case SHIFT_RIGHT:
                    if (item != null) {
                        storage.set(slot, amount(item, give(p, item)));
                    }
                    break;
                case NUMBER_KEY:
                    if (slot != Session.NONE && hotbar >= 0 && hotbar < 9) {
                        ItemStack held = p.getInventory().getItem(hotbar);
                        if (swap(s, slot, item, held, usable)) {
                            p.getInventory().setItem(hotbar, over(held, item));
                        }
                    }
                    break;
                case SWAP_OFFHAND:
                    if (slot != Session.NONE) {
                        ItemStack held = p.getInventory().getItemInOffHand();
                        if (swap(s, slot, item, held, usable)) {
                            p.getInventory().setItemInOffHand(over(held, item));
                        }
                    }
                    break;
                case DOUBLE_CLICK:
                    if (item == null) {
                        collect(s);
                    }
                    break;
                case DROP:
                case CONTROL_DROP:
                    if (item != null && empty(cursor)) {
                        int n = type == ClickType.DROP ? 1 : item.getAmount();
                        storage.set(slot, amount(item, item.getAmount() - n));
                        dropped = amount(item, n);
                    }
                    break;
                case MIDDLE:
                    // The creative copy: a new stack on the cursor, the storage keeps its own.
                    if (item != null && empty(cursor) && p.getGameMode() == GameMode.CREATIVE) {
                        p.setItemOnCursor(amount(item, max(item)));
                    }
                    break;
                default:
                    break;
            }
        }
        if (dropped != null) {
            drop(s, slot, dropped);
        }
        changed(s);
    }

    private void plain(Session s, int slot, ItemStack item, ItemStack cursor, boolean usable, boolean right) {
        Player p = s.viewer;
        if (empty(cursor)) {
            if (item != null) {
                int n = right ? (item.getAmount() + 1) / 2 : item.getAmount();
                s.storage.set(slot, amount(item, item.getAmount() - n));
                p.setItemOnCursor(amount(item, n));
            }
            return;
        }
        cursor = cursor.clone();
        if (item != null && !usable) { // a slot above the limit only gives
            if (item.isSimilar(cursor)) {
                int n = Math.min(item.getAmount(), max(cursor) - cursor.getAmount());
                if (n > 0) {
                    s.storage.set(slot, amount(item, item.getAmount() - n));
                    p.setItemOnCursor(amount(cursor, cursor.getAmount() + n));
                }
            }
            return;
        }
        if (!allowed(s, cursor)) {
            return;
        }
        if (item == null || item.isSimilar(cursor)) {
            int have = item == null ? 0 : item.getAmount();
            int n = Math.min(right ? 1 : cursor.getAmount(), max(cursor) - have);
            if (n > 0) {
                s.storage.set(slot, amount(cursor, have + n));
                p.setItemOnCursor(amount(cursor, cursor.getAmount() - n));
            }
        } else if (cursor.getAmount() <= max(cursor)) {
            s.storage.set(slot, cursor);
            p.setItemOnCursor(item);
        }
    }

    /** Number key and off-hand: put the held stack into the slot. True when the hand must take {@link #over}. */
    private boolean swap(Session s, int slot, ItemStack item, ItemStack held, boolean usable) {
        if (empty(held)) {
            if (item == null) {
                return false;
            }
            s.storage.set(slot, null);
            return true;
        }
        if (!usable || !allowed(s, held)) {
            return false;
        }
        if (held.getAmount() > max(held) && item != null) {
            return false;
        }
        s.storage.set(slot, amount(held, Math.min(held.getAmount(), max(held))));
        return true;
    }

    /** What the hand holds after {@link #swap}: the old item, or the rest of an oversized stack. */
    private static ItemStack over(ItemStack held, ItemStack item) {
        if (item == null && !empty(held)) {
            return amount(held, held.getAmount() - max(held));
        }
        return item;
    }

    /** Double click: fill the stack on the cursor from the page and the inventory, small stacks first. */
    void collect(Session s) {
        Player p = s.viewer;
        PlayerInventory inv = p.getInventory();
        synchronized (s.storage) {
            s.touched = true;
            ItemStack cursor = p.getItemOnCursor();
            if (empty(cursor) || cursor.getAmount() >= max(cursor)) {
                return;
            }
            cursor = cursor.clone();
            int have = cursor.getAmount();
            int max = max(cursor);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < s.shown.length + 36 && have < max; i++) {
                    boolean top = i < s.shown.length;
                    int slot = top ? s.shown[i] : bottomSlot(i - s.shown.length);
                    ItemStack item = top ? slot == Session.NONE ? null : s.storage.get(slot) : inv.getItem(slot);
                    if (empty(item) || !item.isSimilar(cursor) || pass == 0 && item.getAmount() >= max) {
                        continue;
                    }
                    int n = Math.min(item.getAmount(), max - have);
                    ItemStack rest = amount(item, item.getAmount() - n);
                    if (top) {
                        s.storage.set(slot, rest);
                    } else {
                        inv.setItem(slot, rest);
                    }
                    have += n;
                }
            }
            p.setItemOnCursor(amount(cursor, have));
        }
        changed(s);
    }

    /** Shift-click in the own inventory: into the open page, or anywhere when set so or while searching. */
    void deposit(Session s, int inventorySlot) {
        PlayerInventory inv = s.viewer.getInventory();
        synchronized (s.storage) {
            s.touched = true;
            ItemStack item = inv.getItem(inventorySlot);
            if (empty(item)) {
                return;
            }
            item = item.clone();
            boolean allowed = allowed(s, item);
            int capacity = plugin.slots().capacity(s.storage);
            boolean all = s.filtered() || plugin.settings().shiftAllPages;
            int from = all ? 0 : (int) Math.min(capacity, (long) s.page * s.pageSize());
            int to = !allowed ? from : all ? capacity : Math.min(capacity, from + s.pageSize());
            int left = item.getAmount();
            if (max(item) > 1) {
                for (int slot : s.storage.occupied()) {
                    if (slot >= from && slot < to && left > 0) {
                        ItemStack there = s.storage.get(slot);
                        int n = Math.min(left, max(item) - there.getAmount());
                        if (n > 0 && there.isSimilar(item)) {
                            s.storage.set(slot, amount(there, there.getAmount() + n));
                            left -= n;
                        }
                    }
                }
            }
            while (left > 0) {
                int free = s.storage.firstFree(from, to);
                if (free < 0) {
                    break;
                }
                int n = Math.min(left, max(item));
                s.storage.set(free, amount(item, n));
                left -= n;
            }
            inv.setItem(inventorySlot, amount(item, left));
        }
        changed(s);
    }

    /**
     * Spread the cursor over slots. Runs after the drag event, because the server restores the
     * cursor when that event is cancelled; so everything is read again here.
     *
     * @param raw slots of the whole window: the menu first, then the inventory
     */
    void drag(Session s, Collection<Integer> raw, boolean single) {
        PlayerInventory inv = s.viewer.getInventory();
        synchronized (s.storage) {
            s.touched = true;
            ItemStack cursor = s.viewer.getItemOnCursor();
            if (empty(cursor)) {
                return;
            }
            cursor = cursor.clone();
            int size = s.pageSize() + 9;
            boolean asked = false;
            boolean storable = false;
            List<Integer> targets = new ArrayList<>();
            for (int slot : raw) {
                ItemStack there;
                if (slot >= size) {
                    there = slot < size + 36 ? inv.getItem(bottomSlot(slot - size)) : cursor;
                } else {
                    if (slot >= s.shown.length || !usable(s, s.shown[slot])
                            || s.stamps[slot] != s.storage.stamp(s.shown[slot])) {
                        continue;
                    }
                    if (!asked) {
                        asked = true;
                        storable = allowed(s, cursor);
                    }
                    if (!storable) {
                        continue;
                    }
                    there = s.storage.get(s.shown[slot]);
                }
                if (slot < size + 36 && (empty(there) || there.isSimilar(cursor) && there.getAmount() < max(cursor))) {
                    targets.add(slot);
                }
            }
            int left = cursor.getAmount();
            int each = single || targets.isEmpty() ? 1 : Math.max(1, left / targets.size());
            for (int slot : targets) {
                boolean top = slot < size;
                ItemStack there = top ? s.storage.get(s.shown[slot]) : inv.getItem(bottomSlot(slot - size));
                int have = empty(there) ? 0 : there.getAmount();
                int n = Math.min(Math.min(each, left), max(cursor) - have);
                if (n <= 0) {
                    continue;
                }
                if (top) {
                    s.storage.set(s.shown[slot], amount(cursor, have + n));
                } else {
                    inv.setItem(bottomSlot(slot - size), amount(cursor, have + n));
                }
                left -= n;
            }
            s.viewer.setItemOnCursor(amount(cursor, left));
        }
        changed(s);
    }

    /** Window order of the own inventory (three rows, then the hotbar) to inventory slots. */
    private static int bottomSlot(int index) {
        return index < 27 ? index + 9 : index - 27;
    }

    /** Throw an item that already left the storage; when another plugin forbids it, it goes back. */
    private void drop(Session s, int slot, ItemStack item) {
        Player p = s.viewer;
        Location eye = p.getEyeLocation();
        Item entity = p.getWorld().dropItem(eye.clone().subtract(0, 0.3, 0), item);
        entity.setVelocity(eye.getDirection().multiply(0.3));
        entity.setPickupDelay(40);
        PlayerDropItemEvent event = new PlayerDropItemEvent(p, entity);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            ItemStack back = entity.getItemStack().clone();
            entity.remove();
            synchronized (s.storage) {
                ItemStack there = s.storage.get(slot);
                if (there == null) {
                    s.storage.set(slot, back);
                    return;
                }
                if (there.isSimilar(back) && there.getAmount() + back.getAmount() <= max(there)) {
                    s.storage.set(slot, amount(there, there.getAmount() + back.getAmount()));
                    return;
                }
            }
            giveOrDrop(p, back);
        }
    }

    private void changed(Session s) {
        if (s.refusal != null) {
            String refusal = s.refusal;
            s.refusal = null;
            plugin.messages().send(s.viewer, refusal);
        }
        plugin.chestMenu().draw(s);
        plugin.sessions().refreshOthers(s);
    }
}
