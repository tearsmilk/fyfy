package me.tearsmilk.chestfy.chest;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SlotServiceTest {

    @Test
    public void whoLosesOneSlotLosesOneStepOfThePrice() {
        // extra before, bought, extra after
        assertEquals(5, SlotService.boughtLeft(8, 5, 5)); // three given ones go first
        assertEquals(4, SlotService.boughtLeft(8, 5, 4));
        assertEquals(0, SlotService.boughtLeft(8, 5, 0));
        assertEquals(0, SlotService.boughtLeft(8, 5, -20)); // the start amount last
        assertEquals(0, SlotService.boughtLeft(-5, 0, -6));
        // An admin took 10 of the start slots, then 5 were bought.
        assertEquals(4, SlotService.boughtLeft(-5, 5, -6));
        assertEquals(0, SlotService.boughtLeft(-5, 5, -10));
        assertEquals(0, SlotService.boughtLeft(-5, 5, -27));
    }
}
