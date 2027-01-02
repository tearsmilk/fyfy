package me.tearsmilk.rainfy.api;

/** Something that can be written in the lists of a rain file. Register with {@link RainFyApi#registerAction}. */
@FunctionalInterface
public interface RainAction {

    void run(RainContext context, ActionArgs args);
}
