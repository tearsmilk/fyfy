package me.tearsmilk.enchantfy.effects;

import org.bukkit.block.BlockFace;

import java.util.ArrayList;
import java.util.List;

/** The square the drill digs: side x side around the mined block, flat across the way the player looks. */
public final class Area {

    private Area() {
    }

    /** Which plane to dig: looking up or down digs a floor, looking at a wall digs the wall. */
    public static BlockFace face(BlockFace hit, float pitch, float yaw) {
        if (hit != null && hit != BlockFace.SELF) {
            return switch (hit) {
                case UP, DOWN -> BlockFace.UP;
                case NORTH, SOUTH -> BlockFace.NORTH;
                case EAST, WEST -> BlockFace.EAST;
                default -> face(null, pitch, yaw);
            };
        }
        if (Math.abs(pitch) > 45) {
            return BlockFace.UP;
        }
        float y = ((yaw % 360) + 360) % 360;
        return y >= 45 && y < 135 || y >= 225 && y < 315 ? BlockFace.EAST : BlockFace.NORTH;
    }

    /** Whether a block this far from the spawn is under its protection: a square, as the game counts it. */
    static boolean inside(int dx, int dz, int radius) {
        return radius > 0 && Math.max(Math.abs(dx), Math.abs(dz)) <= radius;
    }

    /**
     * Offsets {dx, dy, dz} of every block of the square but the middle one, nearest first.
     * plane UP = floor (x, z), NORTH = wall across z (x, y), EAST = wall across x (z, y).
     */
    public static List<int[]> offsets(BlockFace plane, int side) {
        int r = Math.max(0, (side - 1) / 2);
        List<int[]> out = new ArrayList<>();
        for (int ring = 1; ring <= r; ring++) {
            for (int a = -ring; a <= ring; a++) {
                for (int b = -ring; b <= ring; b++) {
                    if (Math.max(Math.abs(a), Math.abs(b)) != ring) {
                        continue;
                    }
                    out.add(switch (plane) {
                        case UP, DOWN -> new int[] {a, 0, b};
                        case EAST, WEST -> new int[] {0, b, a};
                        default -> new int[] {a, b, 0};
                    });
                }
            }
        }
        return out;
    }
}
