package me.tearsmilk.systematic.trap;

import java.util.List;
import java.util.UUID;

/**
 * A trap that stands. What it put in the world and what was there before is all here, so that it can be taken away
 * exactly, also after a crash (see {@link Journal}).
 *
 * @param world  the name of the world
 * @param until  when it goes away, milliseconds of the clock
 * @param box    the box around all of its blocks
 * @param placed the blocks the trap put in, each with what stood there before
 * @param near   blocks beside them with a state, as they were before
 */
public record Trap(String id, String world, UUID owner, Box box, long until, List<Placed> placed, List<Near> near) {

    /**
     * A block of the world beside the trap that may take a shape after its neighbours (a fence, a wall, a pane, stairs,
     * redstone): its block data before, so that it is the same again afterwards.
     */
    public record Near(int x, int y, int z, String before) {}

    /** A block of the trap: what was there before it and what the trap put there, block data as the game writes it. */
    public record Placed(int x, int y, int z, String before, String after) {}
}
