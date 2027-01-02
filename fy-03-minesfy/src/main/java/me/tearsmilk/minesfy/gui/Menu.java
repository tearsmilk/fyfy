package me.tearsmilk.minesfy.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** An open menu: which slot does what. Items never leave it and never enter it. */
public final class Menu {

    public interface Click {
        void on(Player player, ClickType type);
    }

    /** A block or item shown to the menu by clicking it in the own inventory or with the cursor. */
    public interface Offer {
        void on(Player player, ItemStack item, ClickType type);
    }

    final Inventory inventory;
    final Map<Integer, Click> clicks = new HashMap<>();
    Offer offer;
    private BooleanSupplier alive = () -> true;
    boolean used;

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

    /** Clicks do nothing and the menu closes once this is false, e.g. when the mine was deleted. */
    public Menu whileTrue(BooleanSupplier condition) {
        this.alive = condition;
        return this;
    }

    boolean alive() {
        return alive.getAsBoolean();
    }

    public void onOffer(Offer offer) {
        this.offer = offer;
    }
}
