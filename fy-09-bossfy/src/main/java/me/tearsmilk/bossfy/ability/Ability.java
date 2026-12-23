package me.tearsmilk.bossfy.ability;

/**
 * An ability with its settings already read. Immutable: one object serves all fights at once,
 * so everything that changes lives in local variables or in the {@link AbilityContext} of the cast.
 * {@link #cast} runs on the thread of the arena and must return at once; what happens later is
 * planned with the context. An exception ends only this cast.
 */
public interface Ability {

    void cast(AbilityContext ctx);
}
