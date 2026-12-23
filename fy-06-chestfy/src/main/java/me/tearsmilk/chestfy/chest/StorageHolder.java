package me.tearsmilk.chestfy.chest;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Marks the window of a storage for other plugins: this is the player's ender chest, not just a menu.
 * RelogFy knows this class by its name and keeps the storage shut in combat, do not rename it.
 */
public final class StorageHolder implements InventoryHolder {

    Inventory inventory;

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
