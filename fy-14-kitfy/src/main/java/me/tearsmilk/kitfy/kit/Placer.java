package me.tearsmilk.kitfy.kit;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Puts items into an inventory of 41 places: 0-35, armour 36-39, off hand 40. It works on an array, so it can be tried
 * and thrown away.
 */
public final class Placer {

    private Placer() {}

    private static boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** Whether this item can go to the place it had in the kit. */
    public static boolean own(ItemStack[] places, int slot, boolean equip) {
        return slot >= 0 && slot < places.length && (slot < 36 || equip) && empty(places[slot]);
    }

    /** Places for a full inventory: onto stacks that are there first, only armour and the off hand keep their own. */
    public static List<Integer> tight(List<Integer> slots) {
        List<Integer> out = new ArrayList<>();
        slots.forEach(s -> out.add(tight(s)));
        return out;
    }

    public static int tight(int slot) {
        return slot < 36 ? -1 : slot;
    }

    /** Storage places that are empty. */
    public static int free(ItemStack[] places) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            n += empty(places[i]) ? 1 : 0;
        }
        return n;
    }

    /**
     * All of these or none: first everything whose own place is free, then the rest, onto stacks that are there and
     * into empty places.
     *
     * @param places the inventory, changed in place
     * @param slots  where the items belong, -1 = anywhere
     * @return how many more empty places it takes, 0 = everything is in
     */
    public static int all(ItemStack[] places, List<ItemStack> items, List<Integer> slots, boolean equip) {
        List<ItemStack> over = new ArrayList<>();
        boolean[] done = new boolean[items.size()];
        for (int i = 0; i < done.length; i++) {
            int slot = slots.get(i);
            if (own(places, slot, equip)) {
                put(places, items.get(i), slot, equip);
                done[i] = true;
            }
        }
        for (int i = 0; i < done.length; i++) {
            ItemStack item = items.get(i);
            int rest = done[i] ? 0 : put(places, item, slots.get(i), equip);
            for (ItemStack has : over) {
                int n = has.isSimilar(item) ? Math.min(rest, item.getMaxStackSize() - has.getAmount()) : 0;
                if (n > 0) {
                    has.setAmount(has.getAmount() + n);
                    rest -= n;
                }
            }
            if (rest > 0) {
                ItemStack left = item.clone();
                left.setAmount(rest);
                over.add(left);
            }
        }
        return over.size();
    }

    /**
     * @param places the inventory, changed in place
     * @param slot   where the item belongs, -1 = anywhere
     * @param equip  whether empty places for armour and the off hand may be used
     * @return how many pieces found no room
     */
    public static int put(ItemStack[] places, ItemStack item, int slot, boolean equip) {
        int rest = item.getAmount();
        if (own(places, slot, equip)) {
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
