package me.tearsmilk.bossfy.fight;

/** Hears about fights. Called on the thread of the arena; an exception is logged and does not hurt the fight. */
public interface FightObserver {

    /** The countdown has begun. Not every announced fight gets a boss. */
    default void announced(Fight fight) {}

    /** The boss is in the world. */
    default void spawned(Fight fight) {}

    /** @param phase index of the new phase, 0 is the first (it is not reported) */
    default void phase(Fight fight, int phase) {}

    /** Once per spawned boss. The place for rewards: write them down here before paying anything. */
    default void ended(Fight fight, FightResult result) {}
}
