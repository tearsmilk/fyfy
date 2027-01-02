package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.action.Step;

import java.util.List;

/** One block under a trigger: its actions and when they are due. */
public final class Block {

    /** Period in ticks, 0 when the trigger has none. */
    public final int every;
    /** Percent of the duration (on-phase) or place in the top (on-top-player). */
    public final double at;
    public final List<Step> steps;

    Block(int every, double at, List<Step> steps) {
        this.every = every;
        this.at = at;
        this.steps = steps;
    }
}
