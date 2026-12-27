package me.tearsmilk.systematic.pebble;

import me.tearsmilk.systematic.chest.SpecialChest;
import org.bukkit.block.Barrel;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.PlayerInventory;

/** Where pebbles may lie: on a player and in special chests, if the owner wants also in plain ones. Everything that is not named here refuses them. */
public final class Places {

    /** Setting "storage". */
    private static volatile boolean plainToo;

    private Places() {}

    static void plainToo(boolean yes) {
        plainToo = yes;
    }

    /** Also chests of copper, however old and waxed. Not the ender chest, not shulker boxes. */
    static boolean block(String material) {
        return material.equals("CHEST") || material.equals("TRAPPED_CHEST") || material.equals("BARREL") || material.equals("COPPER_CHEST") || material.endsWith("_COPPER_CHEST");
    }

    private static BlockState state(Inventory inv) {
        if (inv.getLocation() == null) { // a menu of a plugin, even if it says that it belongs to a chest
            return null;
        }
        InventoryHolder holder = inv.getHolder(false);
        if (holder instanceof DoubleChest twice) {
            holder = twice.getLeftSide();
        }
        return holder instanceof BlockState s ? s : null;
    }

    /** A plain chest or barrel. They can lie in it from before, or because the game has put them there. */
    public static boolean plain(Inventory inv) {
        BlockState s = state(inv);
        return (s instanceof Chest || s instanceof Barrel) && block(s.getType().name()) && !SpecialChest.is(s);
    }

    /** A chest of any kind that may have some in it. */
    static boolean chest(Inventory inv) {
        return plain(inv) || SpecialChest.is(state(inv));
    }

    /** The table where the special chest is made; what is left on it goes back to the player. */
    static boolean table(Inventory inv) {
        return inv instanceof CraftingInventory && inv.getType() == InventoryType.WORKBENCH;
    }

    public static boolean allowed(Inventory inv) {
        return inv instanceof PlayerInventory || table(inv) || SpecialChest.is(state(inv)) || plainToo && plain(inv);
    }

    /** One of the game that never has any. What lies in a menu of a plugin may be a picture, so nobody touches it. */
    public static boolean wrong(Inventory inv) {
        if (allowed(inv) || plain(inv)) {
            return false;
        }
        InventoryHolder holder = inv.getHolder(false);
        return !(holder instanceof StorageMinecart) // the loot of a mine lies in it, he takes it out himself
                && (inv.getType() == InventoryType.ENDER_CHEST || inv.getLocation() != null && (holder instanceof BlockState || holder instanceof Entity));
    }
}
