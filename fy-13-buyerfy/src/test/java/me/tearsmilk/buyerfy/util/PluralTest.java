package me.tearsmilk.buyerfy.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PluralTest {

    private static String f(long n) {
        return Messages.plural(n, "Штуковину", "Штуковины", "Штуковин");
    }

    @Test
    public void russianForms() {
        assertEquals("Штуковину", f(1));
        assertEquals("Штуковины", f(2));
        assertEquals("Штуковины", f(4));
        assertEquals("Штуковин", f(5));
        assertEquals("Штуковин", f(11));
        assertEquals("Штуковин", f(12));
        assertEquals("Штуковин", f(14));
        assertEquals("Штуковину", f(21));
        assertEquals("Штуковины", f(22));
        assertEquals("Штуковин", f(25));
        assertEquals("Штуковин", f(111));
        assertEquals("Штуковину", f(101));
        assertEquals("Штуковин", f(0));
        assertEquals("English: one or many", "gizmo", Messages.plural(1, "gizmo", "gizmos", "gizmos"));
        assertEquals("gizmos", Messages.plural(21, "gizmo", "gizmos", "gizmos"));
    }

    @Test
    public void inTexts() {
        assertEquals("за {n} Штуковину и {a} аметистов", Messages.plurals("за {n} {n|Штуковину|Штуковины|Штуковин} и {a} {a|аметист|аметиста|аметистов}", "n", "1", "a", "49"));
        assertEquals("numbers with spaces and colours", "16 384 штуки", Messages.plurals("16 384 {x|штуку|штуки|штук}", "x", "\u00a7e16 384"));
        assertEquals("an unknown word stays", "{q|a|b|c}", Messages.plurals("{q|a|b|c}", "n", "1"));
        assertEquals("3 стака", Messages.plurals("{s} {s|стак|стака|стаков}", "s", "3").replace("{s}", "3"));
    }

    @Test
    public void namesOfItemsAsTokens() {
        String t = Translate.token("COAL");
        assertTrue(Translate.has("Продано: " + t));
        assertFalse(Translate.has("Продано: уголь"));
        assertEquals("Продано: Coal x2", Translate.plain("Продано: " + t + " x2"));
        assertEquals("item.minecraft.tipped_arrow.effect.weakness", Translate.key("TIPPED_ARROW-WEAKNESS"));
        assertEquals("Tipped arrow: weakness", Translate.plain(Translate.token("TIPPED_ARROW-WEAKNESS")));
        assertEquals(0xFFFF55, Translate.rgbOf("\u00a7e"));
        assertEquals(0xE8ECF1, Translate.rgbOf("\u00a7x\u00a7E\u00a78\u00a7E\u00a7C\u00a7F\u00a71"));
    }
}
