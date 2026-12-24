package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.axe.Box;

/** The opening of a portal: a standing rectangle with something solid all around. */
final class Frame {

    interface Ground {
        /** Part of a frame. */
        boolean wall(int x, int y, int z);

        /** May be inside of one. */
        boolean free(int x, int y, int z);
    }

    /** As in the game: up to 21 blocks inside. */
    static final int MOST = 21;

    /** Everything inside the frame. */
    final Box inside;
    /** It stretches along x, else along z. */
    final boolean alongX;

    private Frame(Box inside, boolean alongX) {
        this.inside = inside;
        this.alongX = alongX;
    }

    /** Around this free block, at least so wide and high inside; null = there is none. The four corner blocks do not matter. */
    static Frame find(Ground g, int x, int y, int z, int wide, int high) {
        Frame f = find(g, x, y, z, true, wide, high);
        return f != null ? f : find(g, x, y, z, false, wide, high);
    }

    private static Frame find(Ground g, int x, int y, int z, boolean alongX, int wide, int high) {
        if (!g.free(x, y, z)) {
            return null;
        }
        int dx = alongX ? 1 : 0;
        int dz = alongX ? 0 : 1;
        int low = y;
        while (y - low < MOST && g.free(x, low - 1, z)) {
            low--;
        }
        int left = 0;
        while (left < MOST && g.free(x - dx * (left + 1), low, z - dz * (left + 1))) {
            left++;
        }
        int right = 0;
        while (right < MOST && g.free(x + dx * (right + 1), low, z + dz * (right + 1))) {
            right++;
        }
        int width = left + right + 1;
        if (width < wide || width > MOST) {
            return null;
        }
        int x0 = x - dx * left;
        int z0 = z - dz * left;
        if (row(g, x0, low - 1, z0, dx, dz, width) != width) {
            return null;
        }
        int height = 0;
        while (height <= MOST) {
            int y1 = low + height;
            int walls = row(g, x0, y1, z0, dx, dz, width);
            if (walls == width) {
                break;
            }
            for (int i = 0; i < width; i++) {
                if (!g.free(x0 + dx * i, y1, z0 + dz * i)) {
                    return null;
                }
            }
            if (!g.wall(x0 - dx, y1, z0 - dz) || !g.wall(x0 + dx * width, y1, z0 + dz * width)) {
                return null;
            }
            height++;
        }
        if (height < high || height > MOST) {
            return null;
        }
        return new Frame(new Box(x0, low, z0, x0 + dx * (width - 1), low + height - 1, z0 + dz * (width - 1)), alongX);
    }

    private static int row(Ground g, int x, int y, int z, int dx, int dz, int width) {
        int n = 0;
        for (int i = 0; i < width; i++) {
            n += g.wall(x + dx * i, y, z + dz * i) ? 1 : 0;
        }
        return n;
    }
}
