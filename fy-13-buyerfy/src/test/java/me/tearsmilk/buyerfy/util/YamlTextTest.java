package me.tearsmilk.buyerfy.util;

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

    /** The files of the jar are edited in place, none of them has to be written anew. */
    @Test
    public void theFilesOfTheJar() throws Exception {
        String config = new String(Files.readAllBytes(new File("src/main/resources/config.yml").toPath()), StandardCharsets.UTF_8);
        assertEquals(config.replace("  minutes: 60\n  # Сколько", "  minutes: 5\n  # Сколько"), YamlText.set(config, "5", "rotation", "minutes"));
        assertEquals(config.replace("language: ru_ru", "language: en_en"), YamlText.set(config, "en_en", "language"));
        for (String name : new String[] {"items.yml", "season.yml"}) {
            String text = new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
            String key = name.equals("items.yml") ? "EMERALD" : "ICE";
            String now = YamlText.set(text, "{price: 3}", "items", key);
            assertNotNull(name, now);
            assertEquals(text.split("\n").length, now.split("\n").length);
            assertEquals(text.split("\n").length - 1, YamlText.set(text, null, "items", key).split("\n").length);
        }
    }
}
