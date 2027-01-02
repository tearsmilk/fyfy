package me.tearsmilk.systematic.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/**
 * Traps (трапки): a hollow box that stands around the player who used one for a few seconds. Main thread, except
 * {@link #blockArea} and {@link #unblockArea}, which any thread may call.
 */
public interface Traps {

    /** Whether the mechanic works now. */
    boolean isReady();

    boolean isTrap(ItemStack item);

    /** @return a new stack of trap items of the first kind, at most 64 */
    ItemStack create(int amount);

    /**
     * Whether a trap could stand around this place as far as the places go: not in a switched off world, not near the
     * spawn, not in an area of the config or of another plugin. Other traps and claims are not asked.
     */
    boolean canTrapAt(Location at);

    /**
     * Keeps a box free of traps, for example an event while it runs. Corners in any order, both included.
     *
     * @param id your own name for it, such as "myevent:arena"; the same id again replaces it
     */
    void blockArea(String id, World world, int x1, int y1, int z1, int x2, int y2, int z2);

    void unblockArea(String id);

    /** Id, then "world x1 y1 z1 x2 y2 z2": the areas of other plugins and of the config ("config:NAME"). */
    Map<String, String> blockedAreas();

    /** Whether a trap holds this block now: it cannot be broken or moved. */
    boolean isTrapBlock(Block block);

    /** Whether this place is inside a standing trap. */
    boolean isInsideTrap(Location at);

    /** Puts a trap of the first kind up around him as if he had used one, without item and cooldown. @return whether it stands */
    boolean place(Player player);

    /** The same with a kind of traps/config.yml. @return whether it stands; false for an unknown kind */
    boolean place(Player player, String type);

    /** The ids of the kinds, in the order of traps/config.yml. */
    java.util.List<String> types();

    /** @throws IllegalArgumentException for an unknown kind */
    ItemStack create(String type, int amount);

    /** The escape item (Ливалка), at most 64. */
    ItemStack createEscape(int amount);

    boolean isEscapeItem(ItemStack item);

    /** The kind of a trap item, null when it is none. */
    String trapType(ItemStack item);
}
