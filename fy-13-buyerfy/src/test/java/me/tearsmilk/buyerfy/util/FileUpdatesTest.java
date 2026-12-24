package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FileUpdatesTest {

    private static final String CHANGES = "# note\n@2\n-a: \"one\"\n+a: \"two\"\n-- \"gone\"\n+\n@3\n-a: \"two\"\n+a: \"three\"\n";

    private static InputStream in(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static File file(String text) throws Exception {
        File f = File.createTempFile("texts", ".yml");
        f.deleteOnExit();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    @Test
    public void goesThroughAllVersionsOnceAndKeepsOwnLines() throws Exception {
        File f = file("# comment\nx:\n  a: \"one\"\n  b: \"mine\"\n  l:\n    - \"gone\"\n    - \"stays\"\n");
        assertTrue(FileUpdates.texts(f, in(CHANGES)));
        assertEquals(Arrays.asList("texts-version: 3", "# comment", "x:", "  a: \"three\"", "  b: \"mine\"", "  l:", "    - \"stays\""), Files.readAllLines(f.toPath()));
        assertFalse(FileUpdates.texts(f, in(CHANGES)));
    }

    @Test
    public void skipsStepsTheFileAlreadyHas() throws Exception {
        File f = file("texts-version: 2\na: \"two\"\nl:\n- \"gone\"\n");
        assertTrue(FileUpdates.texts(f, in(CHANGES)));
        assertEquals(Arrays.asList("texts-version: 3", "a: \"three\"", "l:", "- \"gone\""), Files.readAllLines(f.toPath()));
    }

    @Test
    public void textsMissingInAnOldFileComeFromTheBundledOne() {
        YamlConfiguration old = new YamlConfiguration();
        old.set("known", "own");
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.set("known", "default");
        bundled.set("fresh", "default");
        old.setDefaults(bundled);
        Messages m = new Messages(old);
        assertEquals("own", m.raw("known", "x"));
        assertEquals("default", m.raw("fresh", null));
        assertEquals("default", m.plain("fresh"));
        assertEquals("x", m.raw("missing", "x"));
    }

    /** The hologram no longer shows the bar, the blocks left and the ore list: files of version 4 lose exactly these lines. */
    @Test
    public void bundledUpdateDropsTheOreLinesOfTheHologram() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            File f = File.createTempFile("texts", ".yml");
            f.deleteOnExit();
            try (InputStream old = FileUpdatesTest.class.getResourceAsStream("/messages_" + lang + "_v4.yml")) {
                Files.copy(old, f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            try (InputStream changes = FileUpdatesTest.class.getResourceAsStream("/updates/messages_" + lang + ".txt")) {
                assertTrue(FileUpdates.texts(f, changes));
            }
            java.util.List<String> lines = YamlConfiguration.loadConfiguration(f).getStringList("hologram.lines");
            assertEquals(lang + " " + lines, 4, lines.size());
            for (String line : lines) {
                assertFalse(line, line.contains("{bar}") || line.contains("{blocks}") || line.contains("{left}"));
            }
            assertEquals(5, YamlConfiguration.loadConfiguration(f).getInt("texts-version"));
        }
    }
}
