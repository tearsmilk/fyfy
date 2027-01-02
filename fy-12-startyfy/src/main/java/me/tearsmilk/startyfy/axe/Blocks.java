package me.tearsmilk.startyfy.axe;

/** What patterns and masks have to know about blocks. The server gives the answers; tests give their own. */
public interface Blocks {

    /** A full state for what somebody typed ("stone", "oak_stairs[half=top]"), or null when there is no such block. */
    State find(String word);

    /** Whether the block stops a player. */
    boolean solid(State s);

    boolean liquid(State s);

    /** Whether the block is in the group ("wool"); null when there is no such group. */
    Boolean tagged(State s, String tag);

    /** Whether the group exists. */
    boolean isTag(String tag);
}
