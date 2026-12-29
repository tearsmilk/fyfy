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
        for (String like : new String[] {"A1pha", "AIpha", "Aipha", "ALPHA", "A1рhа", "Аlрhа"}) { // the last two with Russian letters
            assertEquals(like, Names.key("Alpha"), Names.key(like));
        }
        assertEquals("zero", Names.key("Alpho"), Names.key("Alph0"));
        assertEquals("a Russian o", Names.key("Alph0"), Names.key("Alphо"));
        assertNotEquals("a and 0 are not alike", Names.key("Alpha"), Names.key("Alph0"));
        assertNotEquals(Names.key("Team6"), Names.key("Teamб"));
        assertNotEquals(Names.key("Team3"), Names.key("Teamз"));
        assertNotEquals(Names.key("Alpha1"), Names.key("Alpha2"));
        assertNotEquals(Names.key("волки"), Names.key("волк"));
    }
}
