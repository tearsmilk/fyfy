package me.tearsmilk.relogfy.display;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DisplayTest {

    @Test
    public void healthNeverLooksDeadWhileAlive() {
        assertEquals("20", Display.number(20D));
        assertEquals("19.2", Display.number(19.22D));
        assertEquals("0.1", Display.number(0.01D));
        assertEquals("0", Display.number(0D));
    }

    @Test
    public void onlyVisibleCharactersCount() {
        assertEquals("\u00a7cabc", Sidebar.cut("\u00a7cabcdef", 3));
        assertEquals("\u00a7cabc", Sidebar.cut("\u00a7cabc", 3));
    }
}
