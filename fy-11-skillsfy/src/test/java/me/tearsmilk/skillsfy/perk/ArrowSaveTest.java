package me.tearsmilk.skillsfy.perk;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ArrowSaveTest {

    @Test
    public void whichServersTakeTheArrowFirst() {
        String[] no = {"1.16.5-R0.1-SNAPSHOT", "1.20-R0.1-SNAPSHOT", "1.20.4-R0.1-SNAPSHOT"};
        String[] yes = {"1.20.5-R0.1-SNAPSHOT", "1.20.6-R0.1-SNAPSHOT", "1.21-R0.1-SNAPSHOT", "1.21.11-R0.1-SNAPSHOT", "26.3.build.31-stable", "26.4.1.build.5"};
        for (String v : no) {
            assertEquals(v, false, FightEffects.ArrowSave.paidBefore(v));
        }
        for (String v : yes) {
            assertEquals(v, true, FightEffects.ArrowSave.paidBefore(v));
        }
    }
}
