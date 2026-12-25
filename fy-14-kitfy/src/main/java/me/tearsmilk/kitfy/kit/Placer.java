package me.tearsmilk.kitfy.kit;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Puts items into an inventory of 41 places: 0-35, armour 36-39, off hand 40. It works on an array, so it can be tried
 * and thrown away.
 */
public final class Placer {

    private Placer() {}

    private static boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /**
     * @param places the inventory, changed in place
     * @param slot   where the item belongs, -1 = anywhere
     * @param equip  whether empty places for armour and the off hand may be used
     * @return how many pieces found no room
     */
    public static int put(ItemStack[] places, ItemStack item, int slot, boolean equip) {
        int rest = item.getAmount();
        if (slot >= 0 && slot < places.length && (slot < 36 || equip) && empty(places[slot])) {
            places[slot] = item.clone(); // a stack that is bigger than usual stays as the kit has it
            return 0;
        }
        int most = Math.max(1, item.getMaxStackSize());
        for (int i = 0; i < 36 && rest > 0; i++) {
            if (!empty(places[i]) && places[i].getAmount() < most && places[i].isSimilar(item)) {
                int n = Math.min(rest, most - places[i].getAmount());
                places[i] = places[i].clone();
                places[i].setAmount(places[i].getAmount() + n);
                rest -= n;
            }
        }
        for (int i = 0; i < 36 && rest > 0; i++) {
            if (empty(places[i])) {
                places[i] = item.clone();
                places[i].setAmount(rest);
                rest = 0;
            }
        }
        return rest;
    }
}
