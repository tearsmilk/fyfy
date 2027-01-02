package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;

import java.util.List;
import java.util.UUID;

/** Whether somebody may take a place. */
final class Overlap {

    private Overlap() {}

    /**
     * @param self the claim that is being changed, or null
     * @param gap how many blocks have to be free between claims of different owners
     * @return a claim of somebody else in the way, or null
     */
    static Claim blocker(ClaimIndex index, String world, Box box, UUID who, Claim self, int gap) {
        List<Claim> near = index.touching(world, gap > 0 ? new Box(box.x1 - gap, box.y1, box.z1 - gap, box.x2 + gap, box.y2, box.z2 + gap) : box);
        for (Claim c : near) {
            if (c != self && !c.owns(who)) {
                return c;
            }
        }
        return null;
    }

    /** Any claim, his own too, whose land shares a block with this box (touching border to border is fine); null = none. */
    static Claim inside(ClaimIndex index, String world, Box box, Claim self) {
        for (Claim c : index.touching(world, box)) {
            if (c != self && c.box != null) {
                return c;
            }
        }
        return null;
    }

    /** How many blocks the box has to move sideways (the shortest way) to stand next to the other one instead of in it. */
    static int away(Box box, Box other) {
        int east = other.x2 - box.x1 + 1;
        int west = box.x2 - other.x1 + 1;
        int south = other.z2 - box.z1 + 1;
        int north = box.z2 - other.z1 + 1;
        return Math.max(0, Math.min(Math.min(east, west), Math.min(south, north)));
    }
}
