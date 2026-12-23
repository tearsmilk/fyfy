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
}
