package me.tearsmilk.clanfy.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class NamesTest {

    @Test
    public void whatIsAllowed() {
        for (String s : new String[] {"ab", "Волки", "Ёжик7", "ABCDEFGHIJKL", "12"}) {
            assertEquals(s, Names.Why.FINE, Names.check(s, 2, 12));
        }
        for (String s : new String[] {"", "a", "ABCDEFGHIJKLM"}) {
            assertEquals(s, Names.Why.LENGTH, Names.check(s, 2, 12));
        }
        for (String s : new String[] {"a b", "&aab", "ab_", "§aab", "%x%", "ab\n", "ї1", "٣٣", "<b>"}) {
            assertEquals(s, Names.Why.LETTERS, Names.check(s, 2, 12));
        }
    }

    @Test
    public void whatIsTheSameName() {
        assertEquals(Names.key("ВОЛКИ"), Names.key("волки"));
        assertEquals("Russian and Latin letters nobody can tell apart", Names.key("МОСТ"), Names.key("MOCT"));
        assertNotEquals(Names.key("волки"), Names.key("волк"));
    }
}
