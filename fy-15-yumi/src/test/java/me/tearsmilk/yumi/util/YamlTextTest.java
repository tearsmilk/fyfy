package me.tearsmilk.yumi.util;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class YamlTextTest {

    private static final String FILE = "# top\nitems:\n  # the black one\n  COAL: {price: 1-2, limit: 5} # my note\n\n  IRON:\n    price: 4 # iron\n    limit: 3\n\n  # gems\n"
            + "  DIAMOND: 40\n\n# the end\nhot:\n  bonus: 50\n";

    @Test
    public void oneLineChangesAndNothingElse() {
        assertEquals(FILE.replace("{price: 1-2, limit: 5}", "{price: 3}"), YamlText.set(FILE, "{price: 3}", "items", "COAL"));
        assertEquals(FILE.replace("bonus: 50", "bonus: 20"), YamlText.set(FILE, "20", "hot", "bonus"));
        assertEquals(FILE.replace("price: 4", "price: 5-6"), YamlText.set(FILE, "5-6", "items", "IRON", "price"));
        assertEquals(FILE.replace("40", "\"a # b\""), YamlText.set(FILE, "\"a # b\"", "items", "DIAMOND"));
    }

    @Test
    public void aBlockBecomesALine() {
        assertEquals(FILE.replace("  IRON:\n    price: 4 # iron\n    limit: 3\n", "  IRON: {price: 9}\n"), YamlText.set(FILE, "{price: 9}", "items", "IRON"));
    }

    @Test
    public void addAndRemove() {
        assertEquals(FILE.replace("  DIAMOND: 40\n", "  DIAMOND: 40\n  GOLD: {price: 7}\n"), YamlText.set(FILE, "{price: 7}", "items", "GOLD"));
        assertEquals(FILE.replace("  DIAMOND: 40\n", ""), YamlText.set(FILE, null, "items", "DIAMOND"));
        assertEquals(FILE, YamlText.set(FILE, null, "items", "NOTHING"));
        assertEquals("a: 1\nb:\n  c:\n    d: 2", YamlText.set("a: 1", "2", "b", "c", "d"));
        assertEquals("b:\n  c: 2", YamlText.set("b: {}", "2", "b", "c"));
    }

    @Test
    public void whatItCannotDoItDoesNotDo() {
        assertNull("inside of braces", YamlText.set(FILE, "7", "items", "COAL", "limit"));
        assertNull("a broken value", YamlText.set(FILE, "{price: ", "items", "COAL"));
    }

    @Test
    public void windowsLines() {
        String text = "a:\r\n  b: 1\r\n  c: 2\r\n";
        String now = YamlText.set(text, "5", "a", "b");
        assertNotNull(now);
        assertEquals("a:\n  b: 5\n  c: 2\n", now.replace("\r", ""));
    }

    @Test
    public void aHashInsideOfQuotesIsNoComment() {
        assertEquals("a: \"new\"\n", YamlText.set("a: \"x\\\" p: [1] #\"\n", "\"new\"", "a"));
        assertEquals("a: \"new\" # mine\n", YamlText.set("a: \"x\\\\\" # mine\n", "\"new\"", "a"));
        assertEquals("a: \"new\"\n", YamlText.set("a: 'it''s # one'\n", "\"new\"", "a"));
    }

    @Test
    public void oneEntryOfAList() {
        String text = "a:\n  b:\n    # mine\n    - \"x.y\" # why\n\n    # more\n    - '-z'\n    - two\n# end\nc: 1\n";
        assertEquals(text.replace("    - two\n", "    - two\n    - \"n\"\n"), YamlText.entry(text, null, "\"n\"", "a", "b"));
        assertEquals(text.replace("    - '-z'\n", ""), YamlText.entry(text, "-z", null, "a", "b"));
        assertEquals(text.replace("    - '-z'\n", "").replace("- two\n", "- two\n    - z\n"), YamlText.entry(text, "-z", "z", "a", "b"));
        assertNull("written in one line", YamlText.entry("a: [x, y]\n", "x", null, "a"));
        assertNull("the last one leaves no list", YamlText.entry("a:\n  - x\n", "x", null, "a"));
        assertEquals("a:\n- x\n- y\nb: 1", YamlText.entry("a:\n- x\nb: 1", null, "y", "a"));
    }
}
