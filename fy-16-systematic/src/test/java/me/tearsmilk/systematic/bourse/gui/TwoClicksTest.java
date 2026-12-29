package me.tearsmilk.systematic.bourse.gui;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TwoClicksTest {

    @Test
    public void aDoubleClickOnlyAsks() {
        TwoClicks t = new TwoClicks();
        assertFalse(t.click(1000, 7, false)); // both clicks of a double click were on the button that did not ask
        assertFalse(t.click(1150, 7, false));
        assertTrue(t.asking(1200, 7));
    }

    @Test
    public void theSecondClickOnTheAskingButtonDoesIt() {
        TwoClicks t = new TwoClicks();
        assertFalse(t.click(1000, 7, false));
        assertTrue(t.asking(1500, 7));
        assertTrue(t.click(1600, 7, true));
        assertFalse("once", t.asking(1700, 7));
    }

    @Test
    public void tooFastIsStillTheDoubleClick() {
        TwoClicks t = new TwoClicks();
        t.click(1000, 7, false);
        assertFalse(t.click(1000 + TwoClicks.GAP - 1, 7, true));
        assertTrue(t.click(1000 + TwoClicks.GAP, 7, true));
    }

    @Test
    public void tooLateAsksAgain() {
        TwoClicks t = new TwoClicks();
        t.click(1000, 7, false);
        assertFalse(t.asking(1000 + TwoClicks.WINDOW + 1, 7));
        assertFalse(t.click(1000 + TwoClicks.WINDOW + 1, 7, true));
        assertTrue(t.asking(1000 + TwoClicks.WINDOW + 2, 7));
    }

    @Test
    public void anotherOrderDoesNotInheritTheQuestion() {
        TwoClicks t = new TwoClicks();
        t.click(1000, 7, false);
        assertFalse(t.asking(1500, 8));
        assertFalse(t.click(1600, 8, true));
    }
}
