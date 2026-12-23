package me.tearsmilk.rainfy.api;

/** A check for "if". Must be quick. When there is no player and one is needed, return false. */
@FunctionalInterface
public interface RainCondition {

    boolean test(RainContext context, ActionArgs args);
}
