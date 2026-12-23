package me.tearsmilk.startyfy.axe;

/** The blocks of one column of the world, as {@link Work} sees them. */
public interface Cells extends Mask.Column {

    /** Go to another column of the same chunk. */
    void column(int x, int z);

    /** The lowest and the highest block of the world. */
    int minY();

    int maxY();

    /** What is there now; air above and below the world. */
    @Override
    State get(int y);

    /** The contents of the block, or null. */
    Nbt.Tag tile(int y);

    /** Puts a block and remembers the old one. Refused silently (and counted) in claims of others and above the limit. */
    void set(int y, State s, Nbt.Tag tile);

    default void set(int y, State s) {
        set(y, s, null);
    }
}
