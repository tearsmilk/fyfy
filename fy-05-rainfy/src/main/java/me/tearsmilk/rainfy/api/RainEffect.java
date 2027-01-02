package me.tearsmilk.rainfy.api;

/**
 * Code attached to a whole rain: "effects: [my_effect]" in its file. It is called at every moment of
 * that rain, before the actions of the config, on the thread that owns the player or drop of the context.
 */
@FunctionalInterface
public interface RainEffect {

    void on(Trigger trigger, RainContext context);
}
