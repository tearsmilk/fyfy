package me.tearsmilk.buyerfy.gui;

/** Where the tiles of the categories stand: centred, with air between them as long as there is room. No Bukkit. */
final class Tiles {

    /** More than this need pages. */
    static final int MOST = 21;

    private Tiles() {}

    /** @return slots in the rows 2 to 4 of a menu */
    static int[] slots(int count) {
        int n = Math.max(0, Math.min(MOST, count));
        int[] out = new int[n];
        int per = n <= 12 ? 4 : 7;
        int lines = (n + per - 1) / per;
        int done = 0;
        for (int line = 0; line < lines; line++) {
            // as even as possible, the longer rows first
            int in = (n - done + lines - line - 1) / (lines - line);
            int row = lines == 1 ? 2 : lines == 2 ? 1 + 2 * line : 1 + line;
            for (int i = 0; i < in; i++) {
                int column = per == 4 ? 5 - in + 2 * i : dense(in, i);
                out[done + i] = row * 9 + column;
            }
            done += in;
        }
        return out;
    }

    /** Side by side; an even number leaves the middle free. */
    private static int dense(int in, int i) {
        int first = 4 - in / 2;
        return in % 2 == 0 && i >= in / 2 ? first + i + 1 : first + i;
    }
}
