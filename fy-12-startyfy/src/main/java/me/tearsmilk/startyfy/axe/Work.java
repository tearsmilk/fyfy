package me.tearsmilk.startyfy.axe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Something to do with the blocks of some chunks. The engine calls it chunk by chunk, each on the thread that owns it. */
public abstract class Work {

    /** The part in one chunk. */
    public interface Part {
        /** A little of the work. @return false when nothing is left */
        boolean step(Cells cells) throws java.io.IOException;
    }

    /** {x, z} of every chunk. */
    public abstract List<int[]> chunks();

    public abstract Part part(int cx, int cz);

    /** For the progress bar: how many small steps all in all. */
    public abstract long steps();

    /** What to do with one column of blocks. */
    public interface Column {
        /** @param c the column: read and write any height of it */
        void at(Cells c, int x, int z);
    }

    /** Every column of a box. */
    public static Work columns(Box box, Column column) {
        return new Work() {
            @Override
            public List<int[]> chunks() {
                List<int[]> out = new ArrayList<>();
                for (int cx = box.x1 >> 4; cx <= box.x2 >> 4; cx++) {
                    boolean back = (cx & 1) == 1; // like a snake, so that neighbours come one after another
                    int from = box.z1 >> 4;
                    int to = box.z2 >> 4;
                    for (int i = 0; i <= to - from; i++) {
                        out.add(new int[] {cx, back ? to - i : from + i});
                    }
                }
                return out;
            }

            @Override
            public long steps() {
                return (long) box.width() * box.length();
            }

            @Override
            public Part part(int cx, int cz) {
                int x1 = Math.max(box.x1, cx << 4);
                int z1 = Math.max(box.z1, cz << 4);
                int x2 = Math.min(box.x2, (cx << 4) + 15);
                int z2 = Math.min(box.z2, (cz << 4) + 15);
                int[] at = {x1, z1};
                return cells -> {
                    if (at[0] > x2) {
                        return false;
                    }
                    cells.column(at[0], at[1]);
                    column.at(cells, at[0], at[1]);
                    if (++at[1] > z2) {
                        at[1] = z1;
                        at[0]++;
                    }
                    return at[0] <= x2;
                };
            }
        };
    }

    /** The pieces of an undo log, given from the last to the first. */
    public static Work back(List<byte[]> pieces) throws java.io.IOException {
        Map<Long, List<byte[]>> byChunk = new HashMap<>();
        List<int[]> order = new ArrayList<>();
        long[] blocks = {0};
        for (byte[] b : pieces) {
            UndoLog.Piece p = UndoLog.unpack(b);
            blocks[0] += p.size;
            byChunk.computeIfAbsent(key(p.cx, p.cz), k -> {
                order.add(new int[] {p.cx, p.cz});
                return new ArrayList<>();
            }).add(b);
        }
        return new Work() {
            @Override
            public List<int[]> chunks() {
                return order;
            }

            @Override
            public long steps() {
                return blocks[0];
            }

            @Override
            public Part part(int cx, int cz) {
                List<byte[]> mine = byChunk.get(key(cx, cz));
                UndoLog.Piece[] now = new UndoLog.Piece[1];
                int[] at = {0, -1}; // which piece, which block of it
                return cells -> {
                    if (at[1] < 0) {
                        if (at[0] >= mine.size()) {
                            return false;
                        }
                        now[0] = UndoLog.unpack(mine.get(at[0]++));
                        at[1] = now[0].size - 1;
                    }
                    UndoLog.Piece p = now[0];
                    int i = at[1]--;
                    cells.column(p.x(i), p.z(i));
                    cells.set(p.y(i), p.states[i], p.tiles.get(i));
                    return at[1] >= 0 || at[0] < mine.size();
                };
            }
        };
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }
}
