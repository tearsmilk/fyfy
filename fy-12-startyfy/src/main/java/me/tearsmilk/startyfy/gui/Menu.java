package me.tearsmilk.startyfy.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** An open menu: which slot does what. Items never leave it and never enter it. */
public final class Menu {

    public interface Click {
        void on(Player player, ClickType type);
    }

    final Inventory inventory;
    final Map<Integer, Click> clicks = new HashMap<>();
    boolean used;

    /** Told when the player leaves the menu, also for another one. */
    public Runnable closed;

    Menu(Inventory inventory) {
        this.inventory = inventory;
    }

    public int size() {
        return inventory.getSize();
    }

    public void put(int slot, ItemStack item, Click click) {
        if (slot >= 0 && slot < inventory.getSize()) {
            inventory.setItem(slot, item);
            if (click == null) {
                clicks.remove(slot);
            } else {
                clicks.put(slot, click);
            }
        }
    }
}
