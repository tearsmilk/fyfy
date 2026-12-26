package me.tearsmilk.meteorfy.meteor;

/** One block the meteorite changes: what was there and what is put there. */
public final class Cell {

    public enum Kind { SHELL, CORE, CRATER, AIR }

    public final int x;
    public final int y;
    public final int z;
    /** Block data as text. Empty until the original has been read. */
    public String original = "";
    public final String placed;
    public final Kind kind;
    /** Part of a piece that is still flying: placed later than the rest. */
    public boolean late;

    public Cell(int x, int y, int z, String placed, Kind kind) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.placed = placed;
        this.kind = kind;
    }

    public static long key(int x, int y, int z) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFF;
    }

    public long key() {
        return key(x, y, z);
    }
}
