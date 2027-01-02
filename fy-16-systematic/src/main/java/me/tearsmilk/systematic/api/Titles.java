package me.tearsmilk.systematic.api;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Titles: a collection per player, one of them active, shown after his name. A copy can become a tag, a NAME_TAG item that
 * is traded and sold like any item; a right click puts it into the collection of whoever uses it. Texts carry section-sign
 * colours (hex as §x§R§R§G§G§B§B).
 */
public interface Titles {

    boolean isReady();

    /** By a hidden mark, not by the look. A tag is always one item that never stacks. Any thread. */
    boolean isTitleTag(ItemStack item);

    /** The id of the title on a tag, null when it is none. Any thread. */
    String tagTitleId(ItemStack item);

    /** The text of a title with its colours, null when there is no such title. Any thread. */
    String text(String titleId);

    /** "case", "unique", "top" or "secret"; null when there is no such title. Any thread. */
    String rarity(String titleId);

    /** 1 Кейсовый, 2 Уникальный, 3 За топ, 4 Секрет; 0 when unknown. Any thread. */
    int rarityOrder(String titleId);

    /** The text of his active title with its colours, "" when none. Any thread. */
    String activeTitle(UUID player);

    /** The id of his active title, "" when none. Any thread. */
    String activeTitleId(UUID player);

    /** A new copy into his collection, also for players who are away. @param name may be null. @return false when it did not work */
    boolean give(UUID player, String name, String titleId, String reason);

    /**
     * The copy behind this tag belongs to another player now (an auction purchase or a won bid): after a wipe it comes back
     * into his collection. The item itself is not touched. Any thread.
     *
     * @param name may be null
     * @return false when it is no tag, or its copy is no tag any more (used already, a dead duplicate); true also when he
     *         owned it already
     */
    boolean transfer(ItemStack tag, UUID newOwner, String name, String reason);
}
