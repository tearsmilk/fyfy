package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Draws storage pages and runs their buttons. Always on the viewer's thread. */
public final class ChestMenu {

    /** What a button does. Runs one tick after the click, when it is safe to open other menus. */
    public interface Action {
        void run(Player player, Session session, ClickType click);
    }

    /** A click on a locked slot; the number is the storage slot, from 0. */
    public interface LockedAction {
        void run(Player player, Session session, int slot, ClickType click);
    }

    private final ChestFyPlugin plugin;
    private final ChestLooks looks;
    private final Map<String, Action> actions = new HashMap<>();
    private LockedAction locked = (player, session, slot, click) -> { };

    public ChestMenu(ChestFyPlugin plugin, ChestLooks looks) {
        this.plugin = plugin;
        this.looks = looks;
        action("previous", (player, session, click) -> turn(session, session.page - (click.isShiftClick() ? plugin.settings().jump : 1)));
        action("next", (player, session, click) -> turn(session, session.page + (click.isShiftClick() ? plugin.settings().jump : 1)));
        action("close", (player, session, click) -> player.closeInventory());
    }

    /** Give a button of menus.yml (chest.buttons.&lt;id&gt;) its meaning. Call once while starting. */
    public void action(String button, Action action) {
        actions.put(button, action);
    }

    public void lockedAction(LockedAction action) {
        this.locked = action;
    }

    // ---- pages ----------------------------------------------------------------------------

    /** Pages of this session: all usable slots, everything stored above them and at least one locked slot. */
    public int pages(Session session) {
        long slots;
        synchronized (session.storage) {
            if (session.filter != null) {
                slots = matching(session).size();
            } else {
                int capacity = plugin.slots().capacity(session.storage);
                boolean more = plugin.settings().showLocked && plugin.slots().room(session.storage) > 0;
                slots = Math.max(capacity + (more ? 1L : 0L), session.storage.last() + 1L);
            }
        }
        return (int) Math.max(1L, (slots + session.pageSize() - 1) / session.pageSize());
    }

    /** Pages that hold slots or items, for placeholders; a page with nothing but locked slots does not count. */
    public int pages(Storage storage) {
        int size = plugin.settings().rows * 9;
        long slots = Math.max(plugin.slots().capacity(storage), storage.last() + 1L);
        return (int) Math.max(1L, (slots + size - 1) / size);
    }

    /** Go to a page (cut to the existing ones), keeping the item on the cursor. */
    public void turn(Session session, int page) {
        int target = Math.max(0, Math.min(pages(session) - 1, page));
        if (target != session.page) {
            session.page = target;
            reopen(session);
            plugin.icons().sound(session.viewer, "page");
        }
    }

    /** Show only matching items, or everything again with null. Items can be taken; new ones go to free slots. */
    public void filter(Session session, Predicate<ItemStack> filter, String text) {
        session.filter = filter;
        session.filterText = filter == null ? "" : text;
        session.page = 0;
        reopen(session);
    }

    private void reopen(Session session) {
        if (!show(session)) {
            plugin.sessions().end(session);
            session.viewer.closeInventory(); // another plugin forbade it: no dead window on the client
        }
    }

    /**
     * Build a new inventory for the session (the title cannot be changed in place) and open it.
     * The item on the cursor would be thrown back by the server, so it is put aside meanwhile.
     */
    boolean show(Session session) {
        Player player = session.viewer;
        session.page = Math.max(0, Math.min(pages(session) - 1, session.page));
        StorageHolder holder = new StorageHolder();
        Inventory inventory = Bukkit.createInventory(holder, session.pageSize() + 9, looks.title(session, pages(session)));
        holder.inventory = inventory;
        session.inventory = inventory;
        draw(session);
        ItemStack cursor = player.getItemOnCursor();
        boolean carrying = !Storage.isEmpty(cursor);
        if (carrying) {
            cursor = cursor.clone();
            player.setItemOnCursor(null);
        }
        boolean opened = false;
        try {
            opened = player.openInventory(inventory) != null && plugin.sessions().of(player) == session;
        } finally {
            if (carrying) {
                if (opened) {
                    player.setItemOnCursor(cursor);
                } else {
                    ClickEngine.giveOrDrop(player, cursor);
                }
            }
        }
        return opened;
    }

    /** Draw again after a change from outside. */
    void redraw(Session session) {
        if (session.inventory != null) {
            if (session.page >= pages(session)) {
                reopen(session);
            } else {
                draw(session);
            }
        }
    }

    private List<Integer> matching(Session session) {
        List<Integer> found = new ArrayList<>();
        for (int slot : session.storage.occupied()) {
            if (session.filter.test(session.storage.get(slot))) {
                found.add(slot);
            }
        }
        return found;
    }

    /** Copy the page into the inventory. What is stored and how it is numbered is read in one step. */
    void draw(Session session) {
        int size = session.pageSize();
        int[] shown = new int[size];
        long[] stamps = new long[size];
        ItemStack[] items = new ItemStack[size];
        int capacity;
        synchronized (session.storage) {
            capacity = plugin.slots().capacity(session.storage);
            List<Integer> found = session.filter == null ? null : matching(session);
            for (int i = 0; i < size; i++) {
                long slot = (long) session.page * size + i;
                if (found != null) {
                    slot = slot < found.size() ? found.get((int) slot) : Session.NONE;
                }
                shown[i] = slot >= Storage.MAX ? Session.NONE : (int) slot;
                if (shown[i] != Session.NONE) {
                    items[i] = session.storage.get(shown[i]);
                    stamps[i] = session.storage.stamp(shown[i]);
                }
            }
        }
        session.shown = shown;
        session.stamps = stamps;
        ItemStack lockedIcon = null;
        ItemStack filler = looks.filler(session);
        boolean buyable = plugin.settings().showLocked && plugin.slots().room(session.storage) > 0;
        for (int i = 0; i < size; i++) {
            ItemStack icon = items[i];
            if (icon == null && shown[i] == Session.NONE) {
                icon = filler;
            } else if (icon == null && shown[i] >= capacity) {
                if (!buyable) {
                    icon = filler;
                } else if (shown[i] == capacity) {
                    icon = looks.locked(session, shown[i], true);
                } else {
                    icon = lockedIcon == null ? lockedIcon = looks.locked(session, shown[i], false) : lockedIcon;
                }
            }
            session.inventory.setItem(i, icon);
        }
        int pages = pages(session);
        for (int i = 0; i < 9; i++) {
            String button = looks.button(i);
            ItemStack icon = button == null ? null : looks.buttonIcon(session, button, pages);
            session.inventory.setItem(size + i, icon == null ? filler : icon);
        }
    }

    // ---- clicks on things that are not items ----------------------------------------------------

    void clickButton(Session session, int column, ClickType click) {
        String button = looks.button(column);
        Action action = button == null ? null : actions.get(button);
        if (action != null) {
            later(session, () -> action.run(session.viewer, session, click));
        }
    }

    void clickLocked(Session session, int slot, ClickType click) {
        later(session, () -> locked.run(session.viewer, session, slot, click));
    }

    /** Opening or closing inventories inside a click event is not safe. */
    private void later(Session session, Runnable task) {
        plugin.sched().entity(session.viewer, () -> {
            if (plugin.sessions().of(session.viewer) == session) {
                task.run();
            }
        }, () -> { });
    }
}
