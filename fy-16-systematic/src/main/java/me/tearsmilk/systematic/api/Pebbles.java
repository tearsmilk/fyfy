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

    /**
     * Like {@link #take}, for a purchase in two steps: hold, hand over what he has paid for, then {@link #confirm}. When
     * that does not work, {@link #release}. If the server dies before one of them, he gets his pebbles back.
     *
     * @return a number for the two methods, 0 = he has fewer; then nothing has changed
     */
    long hold(Player player, int amount, String reason);

    /** He has what he has paid for. @return false when the number is not open (any more) */
    boolean confirm(long hold);

    /** He gets them back, within a second or when he comes. @return false when the number is not open (any more) */
    boolean release(long hold);

    /**
     * For the time after a crash: whether {@link #confirm} had worked for this number. Otherwise the pebbles went back to
     * the player. Known for the last 2000 purchases. Any thread.
     */
    boolean wasConfirmed(long hold);

    /** All or nothing, nothing is dropped. @return false when there is no room; see {@link #send} */
    boolean give(Player player, int amount, String reason);

    /** Also for players who are away: he gets them within a second or when he comes, what does not fit lies at his feet. @param name may be null */
    boolean send(UUID player, String name, int amount, String reason);

    // ---------------------------------------------------------------- a store of another plugin (an auction)

    /**
     * Ends a {@link #hold} like {@link #confirm}, and the pebbles lie in the store of the calling plugin from now on, written in
     * the journal of Systematic. Only what lies in a store can come out of it again, see {@link #deliver}. {@link #wasConfirmed}
     * is true for it afterwards. Any thread.
     *
     * @param store a name of a-z, 0-9, _ and -, at most 32, e.g. "auction"
     * @return false when the hold is not open (any more), the name is none, or Systematic is off or too old
     */
    default boolean store(long hold, String store) {
        return false;
    }

    /**
     * Out of a store to a player: real pebbles into his inventory within a second, or when he comes; what does not fit lies at
     * his feet. Once for a key: called again with the same key (after a crash) it gives nothing more and is true. Any thread.
     *
     * @param key    unique for this delivery, no spaces, at most 120 signs, e.g. "auction:lot-81:buyer"
     * @param name   his name, may be null
     * @return true when it is done now or was done before with this key; false when the store has fewer, a name or the key is
     *         none, the disk is full, or Systematic is off or too old: then nothing has changed
     */
    default boolean deliver(String key, UUID player, String name, int amount, String store, String reason) {
        return false;
    }

    /**
     * Out of a store for good, nobody gets them (e.g. unclaimed too long). Once for a key, like {@link #deliver}; the keys of
     * both share one list. Any thread.
     *
     * @return true when it is done now or was done before with this key; false when the store has fewer, the store or the key
     *         is none, the disk is full, or Systematic is off or too old: then nothing has changed
     */
    default boolean discard(String key, int amount, String store, String reason) {
        return false;
    }

    /** Whether a delivery or a discard with this key has happened. Any thread. */
    default boolean delivered(String key) {
        return false;
    }

    /** How many pebbles lie in the store. Any thread. */
    default long stored(String store) {
        return 0;
    }
}
