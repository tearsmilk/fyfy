package me.tearsmilk.systematic.pebble;

import org.bukkit.block.Barrel;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.PlayerInventory;

/** Where pebbles may lie: on a player and in plain chests that stand in the world. Everything that is not named here refuses them. */
public final class Places {

    private Places() {}

    /** Also chests of copper, however old and waxed. Not the ender chest, not shulker boxes. */
    static boolean block(String material) {
        return material.equals("CHEST") || material.equals("TRAPPED_CHEST") || material.equals("BARREL") || material.equals("COPPER_CHEST") || material.endsWith("_COPPER_CHEST");
    }

    public static boolean allowed(Inventory inv) {
        if (inv instanceof PlayerInventory) {
            return true;
        }
        if (inv.getLocation() == null) { // a menu of a plugin, even if it says that it belongs to a chest
            return false;
        }
        InventoryHolder holder = inv.getHolder(false);
        if (holder instanceof DoubleChest twice) {
            holder = twice.getLeftSide();
        }
        return (holder instanceof Chest || holder instanceof Barrel) && block(((BlockState) holder).getType().name());
    }

    /** One of the game that refuses them. What lies in a menu of a plugin may be a picture, so nobody touches it. */
    public static boolean wrong(Inventory inv) {
        if (allowed(inv)) {
            return false;
        }
        InventoryHolder holder = inv.getHolder(false);
        return !(holder instanceof StorageMinecart) // the loot of a mine lies in it, he takes it out himself
                && (inv.getType() == InventoryType.ENDER_CHEST || inv.getLocation() != null && (holder instanceof BlockState || holder instanceof Entity));
    }
}
