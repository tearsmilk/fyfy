package me.tearsmilk.enchantfy.enchant;

/** Where the effect of an enchantment comes from. */
public enum Kind {
    /** A real enchantment of the game, also above its usual highest level. */
    VANILLA,
    /** Our own: a mark on the item and a line of its lore, the effect is ours. */
    CUSTOM,
    /** Mending of the game, in parts on our books; fused to the whole it is the ordinary book of the game. */
    MENDING
}
