package me.tearsmilk.startyfy.custom;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.Collections;
import java.util.Map;

/**
 * A custom menu one player looks at. Being the holder of the window, it marks the window as ours: every click and drag
 * in a window with this holder is cancelled, also after the menu is forgotten, so nothing can ever be taken out of it.
 */
final class View implements InventoryHolder {

    final MenuSpec spec;
    final Player player;
    /** 0 = the first page. Only on the thread of the player. */
    int page;
    Inventory inventory;
    /** What each slot shows now (the else-item when that one is shown). */
    volatile Map<Integer, ItemSpec> shown = Collections.emptyMap();
    /** Stops the refresh timer; null = none. */
    Runnable timer;

    View(MenuSpec spec, Player player, int page) {
        this.spec = spec;
        this.player = player;
        this.page = page;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void stop() {
        Runnable t = timer;
        timer = null;
        if (t != null) {
            t.run();
        }
    }
}
