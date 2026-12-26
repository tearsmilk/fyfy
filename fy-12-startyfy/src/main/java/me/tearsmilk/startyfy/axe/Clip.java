package me.tearsmilk.startyfy.axe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Copied blocks with their contents. (0,0,0) is the corner with the smallest coordinates;
 * offset says where that corner lies as seen from the player at the moment of the copying.
 */
public final class Clip {

    public static final int NOTHING = 0;

    public final int width;
    public final int height;
    public final int length;
    public final int offsetX;
    public final int offsetY;
    public final int offsetZ;
    /** Where the player stood when he copied; null for a file. */
    volatile int[] from;
    /** Index 0 stands for "no block here": such places are left alone by a paste. */
    private final List<State> palette = new ArrayList<>();
    private final Map<State, Integer> ids = new IdentityHashMap<>();
    private final char[] blocks;
    private final Map<Integer, Nbt.Tag> tiles = new HashMap<>();

    public Clip(int width, int height, int length, int offsetX, int offsetY, int offsetZ) {
        if (width < 1 || height < 1 || length < 1 || (long) width * height * length > Integer.MAX_VALUE - 16) {
            throw new IllegalArgumentException("size " + width + " " + height + " " + length);
        }
        this.width = width;
        this.height = height;
        this.length = length;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
        this.blocks = new char[width * height * length];
        palette.add(null);
    }

    public int index(int x, int y, int z) {
        return (y * length + z) * width + x;
    }

    public long volume() {
        return blocks.length;
    }

    /** Different regions of a Folia server may write different places at the same time. */
    public void set(int x, int y, int z, State s, Nbt.Tag tile) {
        int i = index(x, y, z);
        int id = 0;
        if (s != null) {
            synchronized (ids) {
                Integer known = ids.get(s);
                if (known == null) {
                    known = palette.size();
                    if (known > Character.MAX_VALUE) {
                        throw new IllegalStateException("Too many different blocks");
                    }
                    palette.add(s);
                    ids.put(s, known);
                }
                id = known;
            }
        }
        blocks[i] = (char) id;
        synchronized (tiles) {
            if (tile != null) {
                tiles.put(i, tile);
            } else if (!tiles.isEmpty()) {
                tiles.remove(i);
            }
        }
    }

    /** The state, or null when nothing was copied here. */
    public State get(int x, int y, int z) {
        return palette.get(blocks[index(x, y, z)]);
    }

    /** Contents of a chest, text of a sign ... without coordinates; or null. */
    public Nbt.Tag tile(int x, int y, int z) {
        return tiles.isEmpty() ? null : tiles.get(index(x, y, z));
    }

    public int tileCount() {
        return tiles.size();
    }

    public Clip turn(Turn t) {
        int ax = t.turnX(0, 0);
        int ay = t.turnY(0);
        int az = t.turnZ(0, 0);
        int bx = t.turnX(width - 1, length - 1);
        int by = t.turnY(height - 1);
        int bz = t.turnZ(width - 1, length - 1);
        int cornerX = Math.min(ax, bx);
        int cornerY = Math.min(ay, by);
        int cornerZ = Math.min(az, bz);
        // the offset is a place like any other: turn both corners around the player and take the smaller one
        int ox = Math.min(t.turnX(offsetX, offsetZ), t.turnX(offsetX + width - 1, offsetZ + length - 1));
        int oy = Math.min(t.turnY(offsetY), t.turnY(offsetY + height - 1));
        int oz = Math.min(t.turnZ(offsetX, offsetZ), t.turnZ(offsetX + width - 1, offsetZ + length - 1));
        Clip out = new Clip(Math.abs(bx - ax) + 1, height, Math.abs(bz - az) + 1, ox, oy, oz);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    State s = get(x, y, z);
                    if (s != null) {
                        out.set(t.turnX(x, z) - cornerX, t.turnY(y) - cornerY, t.turnZ(x, z) - cornerZ, t.turn(s), tile(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    /** How many of each block, by type; the most frequent are not sorted here. */
    public Map<String, Integer> count() {
        int[] n = new int[palette.size()];
        for (char c : blocks) {
            n[c]++;
        }
        Map<String, Integer> out = new TreeMap<>();
        for (int i = 1; i < n.length; i++) {
            if (n[i] > 0) {
                out.merge(palette.get(i).shortType(), n[i], Integer::sum);
            }
        }
        return out;
    }

    List<State> palette() {
        return palette;
    }

    int id(int index) {
        return blocks[index];
    }

    public Box boxAt(int x, int y, int z) {
        return new Box(x + offsetX, y + offsetY, z + offsetZ, x + offsetX + width - 1, y + offsetY + height - 1, z + offsetZ + length - 1);
    }
}
