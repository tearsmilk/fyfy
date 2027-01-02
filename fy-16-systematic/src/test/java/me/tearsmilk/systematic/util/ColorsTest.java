package me.tearsmilk.systematic.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ColorsTest {

    private static String p(String s) {
        return Colors.parse(s).replace('\u00a7', '&');
    }

    @Test
    public void legacyAndHex() {
        assertEquals("&ahi", p("&ahi"));
        assertEquals("&a&lhi", p("&a&lhi"));
        assertEquals("&x&f&f&0&0&1&1hi", p("&#FF0011hi"));
        assertEquals("&x&f&f&0&0&1&1hi", p("<#ff0011>hi"));
        assertEquals("&x&f&f&0&0&1&1hi", p("{#ff0011}hi"));
        assertEquals("plain & simple", p("plain & simple"));
    }

    @Test
    public void colourCodeDropsBoldLikeVanilla() {
        assertEquals("&a&lx&by", p("&a&lx&by"));
        assertEquals("&a&lx&ry", p("&a&lx&ry"));
    }

    @Test
    public void gradientHitsBothEndsAndKeepsBold() {
        assertEquals("&x&f&f&0&0&0&0&lA&x&8&0&0&0&8&0&lB&x&0&0&0&0&f&f&lC", p("<gradient:#FF0000:#0000FF>&lABC</gradient>"));
        assertTrue(p("<gradient:#FF0000:#00FF00:#0000FF>ABC</gradient>").contains("&x&0&0&f&f&0&0B"));
        assertEquals("&x&f&f&0&0&0&0A", p("<gradient:#FF0000:#0000FF>A</gradient>"));
        assertTrue(p("<rainbow>abc</rainbow>").startsWith("&x"));
    }

    @Test
    public void colourReturnsAfterGradientAndClosingTags() {
        assertEquals("&7a&x&f&f&0&0&0&0b&7c", p("&7a<gradient:#FF0000:#0000FF>b</gradient>c"));
        assertEquals("&7a&x&f&f&5&5&5&5b&7c", p("&7a<red>b</red>c"));
    }

    @Test
    public void foreignTagsStayWhole() {
        assertEquals("<shift:-8><glyph:menu>", p("<shift:-8><glyph:menu>"));
        assertTrue(p("<gradient:#FF0000:#0000FF>a<glyph:menu>b</gradient>").contains("<glyph:menu>"));
        assertEquals("a < b > c", p("a < b > c"));
    }

    @Test
    public void parsingTwiceChangesNothing() {
        String once = Colors.parse("&7a<gradient:#FF0000:#0000FF>&lbcd</gradient>&#123456e");
        assertEquals(once, Colors.parse(once));
        assertEquals("&#ff0011&lhi", Colors.toAmpersand(Colors.parse("&#FF0011&lhi")));
    }
}
