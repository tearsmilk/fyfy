package me.tearsmilk.skillsfy.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** A menu of buttons. Items never leave it and never enter it. */
final class Menu implements InventoryHolder {

    interface Click {
        void on(Player player, ClickType type);
    }

    Inventory inventory;
    final Map<Integer, Click> clicks = new HashMap<>();
    /** Menus with the same key are the same window: a newer one is drawn into the open one, so the mouse stays where it is. */
    String key = "";
    boolean used;
    /** Drawn anew in the open window: until then clicks still belong to the look before, so a double click does not buy twice. */
    long quietUntil;

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    int size() {
        return inventory.getSize();
    }

    void put(int slot, ItemStack item, Click click) {
        inventory.setItem(slot, item);
        if (click == null) {
            clicks.remove(slot);
        } else {
            clicks.put(slot, click);
        }
    }
}
