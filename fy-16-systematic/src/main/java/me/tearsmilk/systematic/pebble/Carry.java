package me.tearsmilk.systematic.pebble;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

/** Pebbles on a player. Main thread. */
public final class Carry {

    private static final NamespacedKey NUMBER = new NamespacedKey("systematic", "pebble-change");
    private final Pebble pebble;

    public Carry(Pebble pebble) {
        this.pebble = pebble;
    }

    /** Saved in the same file as his inventory: which change was the last one it has. */
    public long number(Player p) {
        return p.getPersistentDataContainer().getOrDefault(NUMBER, PersistentDataType.LONG, 0L);
    }

    /** Both on the disk now. */
    public void save(Player p, long number) {
        p.getPersistentDataContainer().set(NUMBER, PersistentDataType.LONG, number);
        p.saveData();
    }

    public int count(Player p) {
        int n = Pebble.is(p.getInventory().getItemInOffHand()) ? p.getInventory().getItemInOffHand().getAmount() : 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            n += Pebble.is(item) ? item.getAmount() : 0;
        }
        return n;
    }

    public int room(Player p) {
        int n = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            n += item == null || item.isEmpty() ? 64 : Pebble.is(item) ? 64 - item.getAmount() : 0;
        }
        return n;
    }

    /** @return how many he had, at most n */
    public int remove(Player p, int n) {
        PlayerInventory inv = p.getInventory();
        int left = n;
        for (int i = 0; i <= 36 && left > 0; i++) {
            int slot = i == 36 ? 40 : i; // the off hand last
            ItemStack item = inv.getItem(slot);
            if (Pebble.is(item)) {
                int k = Math.min(left, item.getAmount());
                left -= k;
                item = item.clone();
                item.setAmount(item.getAmount() - k);
                inv.setItem(slot, item.isEmpty() ? null : item);
            }
        }
        return n - left;
    }

    /** @return how many did not fit */
    public int add(Player p, int n) {
        PlayerInventory inv = p.getInventory();
        int left = n;
        for (boolean empty : new boolean[] {false, true}) { // to those that are there first
            for (int i = 0; i < 36 && left > 0; i++) {
                ItemStack item = inv.getItem(i);
                boolean free = item == null || item.isEmpty();
                if (empty ? free : Pebble.is(item)) {
                    int had = free ? 0 : item.getAmount();
                    int k = Math.min(left, 64 - had);
                    if (k > 0) {
                        inv.setItem(i, pebble.create(had + k));
                        left -= k;
                    }
                }
            }
        }
        return left;
    }

    /** What does not fit lies at his feet. */
    public void drop(Player p, int n) {
        lay(p.getLocation(), add(p, n));
    }

    /** On the ground, where they do not roll away. */
    public void lay(Location at, int n) {
        for (int left = n; left > 0; left -= 64) {
            at.getWorld().dropItem(at, pebble.create(left)).setVelocity(new Vector());
        }
    }
}
