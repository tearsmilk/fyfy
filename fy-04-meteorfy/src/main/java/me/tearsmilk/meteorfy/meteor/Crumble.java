package me.tearsmilk.meteorfy.meteor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The blocks that fall off together with a mined one, so that a big body does not take hours. */
final class Crumble {

    /** {dx, dy, dz} around a block, the nearest first. */
    private static final List<int[]> AROUND = new ArrayList<>();

    static {
        for (int far = 1; far <= 3; far++) {
            for (int y = 1; y >= -1; y--) {
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        if (x * x + y * y + z * z == far) {
                            AROUND.add(new int[] {x, y, z});
                        }
                    }
                }
            }
        }
    }

    private Crumble() {}

    /** @return places of up to so many blocks of the same kind that touch this one */
    static List<int[]> around(Map<Long, Cell.Kind> blocks, int x, int y, int z, Cell.Kind kind, int count) {
        List<int[]> out = new ArrayList<>();
        for (int[] d : AROUND) {
            if (out.size() >= count) {
                break;
            }
            if (blocks.get(Cell.key(x + d[0], y + d[1], z + d[2])) == kind) {
                out.add(new int[] {x + d[0], y + d[1], z + d[2]});
            }
        }
        return out;
    }
}
