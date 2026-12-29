package me.tearsmilk.auctionfy.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** An open menu: which slot does what. Items never leave it and never enter it. It draws itself again after every click. */
public final class Menu {

    public interface Click {
        void on(Player player, ClickType type);
    }

    /** An item of the own inventory that was clicked. */
    public interface Offer {
        void on(Player player, ItemStack item);
    }

    final Inventory inventory;
    final Map<Integer, Click> clicks = new HashMap<>();
    private final Consumer<Menu> draw;
    /** Shows a countdown: drawn every second. */
    final boolean live;
    Offer offer;
    long drawn;

    public Menu(String title, int rows, boolean live, Consumer<Menu> draw) {
        this(Bukkit.createInventory(null, rows * 9, title), live, draw);
    }

    private Menu(Inventory inventory, boolean live, Consumer<Menu> draw) {
        this.inventory = inventory;
        this.live = live;
        this.draw = draw;
    }

    /** Looks like a crafting table: 0 is the result, 1 to 9 the grid. */
    public static Menu table(String title, Consumer<Menu> draw) {
        return new Menu(Bukkit.createInventory(null, InventoryType.WORKBENCH, title), false, draw);
    }

    /** Five places in a row. */
    public static Menu hopper(String title, boolean live, Consumer<Menu> draw) {
        return new Menu(Bukkit.createInventory(null, InventoryType.HOPPER, title), live, draw);
    }

    void draw() {
        drawn = System.nanoTime();
        clicks.clear();
        ItemStack[] empty = new ItemStack[inventory.getSize()];
        shown = empty;
        draw.accept(this);
        ItemStack[] before = inventory.getContents();
        for (int i = 0; i < shown.length; i++) { // only what is different is sent to the player
            if (shown[i] == null ? before[i] != null : !shown[i].equals(before[i])) {
                inventory.setItem(i, shown[i]);
            }
        }
    }

    private ItemStack[] shown = new ItemStack[0];

    public int size() {
        return inventory.getSize();
    }

    public void put(int slot, ItemStack item, Click click) {
        if (slot >= 0 && slot < shown.length) {
            shown[slot] = item;
            if (click == null) {
                clicks.remove(slot);
            } else {
                clicks.put(slot, click);
            }
        }
    }

    public void onOffer(Offer offer) {
        this.offer = offer;
    }
}
