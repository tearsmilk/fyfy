package me.tearsmilk.systematic.api;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Pebbles, the physical currency. Everything with a player only on the main thread. An amount below 1 changes nothing and is false. */
public interface Pebbles {

    /** Whether the mechanic is on. While it is off {@link #isPebble} still answers, and everything that changes something is false. */
    boolean isReady();

    /** Decided by a mark inside of the item, not by its look. Null and air are none. Any thread. */
    boolean isPebble(ItemStack item);

    /** Real ones. @param amount 1 to 64, everything else is cut to that */
    ItemStack create(int amount);

    /** Looks the same and is none: for menus, where a real one could be taken out. */
    ItemStack icon(int amount);

    /** How many he carries: 36 slots and the off hand. */
    int count(Player player);

    /** How many more fit into his 36 slots. */
    int room(Player player);

    /**
     * All or nothing.
     *
     * @param reason what for, for the journal
     * @return false when he has fewer; then nothing has changed
     */
    boolean take(Player player, int amount, String reason);

    /** All or nothing, nothing is dropped. @return false when there is no room; see {@link #send} */
    boolean give(Player player, int amount, String reason);

    /** Into the box of a player, who may be away. He takes them out in /kameshki. @param name may be null */
    boolean send(UUID player, String name, int amount, String reason);

    /** The lowest price for which one is for sale between players now, 0 = nothing is for sale. Any thread. */
    double price();

    /** What one has cost on average in the last 24 hours, 0 = nothing was sold. Any thread. */
    double average();
}
