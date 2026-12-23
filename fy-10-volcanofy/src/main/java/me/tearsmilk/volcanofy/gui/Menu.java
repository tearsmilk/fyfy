package me.tearsmilk.volcanofy.gui;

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

    /** A click on a thing in the player's own inventory below the menu; the thing stays where it is. */
    public interface Pick {
        void on(Player player, ItemStack copy);
    }

    final Inventory inventory;
    final Map<Integer, Click> clicks = new HashMap<>();
    Pick pick;
    boolean used;

    Menu(Inventory inventory) {
        this.inventory = inventory;
    }

    public void pick(Pick pick) {
        this.pick = pick;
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
