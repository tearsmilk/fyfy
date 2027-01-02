package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * One viewer looking at one page of one storage. The inventory is a picture: it is only drawn,
 * never read. Used on the viewer's thread only, apart from the final fields.
 */
public final class Session {

    public static final int NONE = -1;

    public final Player viewer;
    public final Storage storage;
    /** False for an admin looking into somebody else's storage. */
    public final boolean own;
    /** Rows with slots; the row below them holds the buttons. */
    public final int rows;

    /** Page from 0. Change through {@link ChestMenu#turn}. */
    int page;
    /** Search: only matching items are shown and nothing is numbered by pages of slots. Null = off. */
    Predicate<ItemStack> filter;
    String filterText = "";

    Inventory inventory;
    /** Storage slot shown in each menu slot, or NONE. */
    int[] shown = new int[0];
    long[] stamps = new long[0];
    /** Items moved since the last save of the viewer and the storage. Set under the storage lock, before the move. */
    volatile boolean touched;
    /** {@link Storage#revision} right after the last sorting. */
    long sorted = -1L;
    /** Why the last item was refused; sent after the storage lock is released. */
    String refusal;
    /** The client gets the real contents at the end of this tick. */
    boolean stale;

    Session(Player viewer, Storage storage, int rows) {
        this.viewer = viewer;
        this.storage = storage;
        this.own = viewer.getUniqueId().equals(storage.owner());
        this.rows = rows;
    }

    public UUID viewerId() {
        return viewer.getUniqueId();
    }

    public int page() {
        return page;
    }

    public int pageSize() {
        return rows * 9;
    }

    public String filterText() {
        return filterText;
    }

    public boolean filtered() {
        return filter != null;
    }
}
