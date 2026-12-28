package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.util.Messages;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PageTest {

    /** The second line of a list had no colour: the first one ended in the colour the second begins with. */
    @Test
    public void everyLineHasItsOwnColour() {
        String mine = "&#FFD54F- &fgems: &#FFD54F49\n&#FFD54F- &fplants: &#FFD54F7\n&#FFD54F- &fall";
        String[] parts = Page.lines("{mine}", "mine", mine, "one", "5");
        assertEquals(3, parts.length);
        String first = Messages.format(null, parts[0], "mine", mine);
        for (String part : parts) {
            String shown = Messages.format(null, part, "mine", mine);
            assertTrue(shown.replace('\u00a7', '&'), shown.startsWith(first.substring(0, first.indexOf('-') + 1)));
        }
        assertTrue("so it begins with one", first.startsWith("\u00a7"));
        assertArrayEquals(new String[] {"a {one} b"}, Page.lines("a {one} b", "one", "5"));
    }
}
