package me.tearsmilk.startyfy.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Rubies are amethysts now: untouched default lines of the owner get the new words, his own lines stay. */
public class LineUpgradeTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private static String table() {
        InputStream in = LineUpgradeTest.class.getClassLoader().getResourceAsStream("upgrade-lines.txt");
        return new Scanner(in, "UTF-8").useDelimiter("\\A").next();
    }

    @Test
    public void untouchedLinesChangeOwnOnesStay() throws Exception {
        File modules = new File(dir.getRoot(), "modules");
        assertTrue(modules.mkdirs());
        File f = new File(modules, "rubies.yml");
        Files.write(f.toPath(), ("# Рубины: вторая валюта рядом с обычными деньгами, для доната и наград. Только целые числа.\r\n"
                + "name: \"Рубины\"\r\nsymbol: \"♦\"\r\ncolor: \"#FF0000\"\r\n# my own note about рубины\r\n").getBytes(StandardCharsets.UTF_8));
        List<String> done = LineUpgrade.run(dir.getRoot(), table(), t -> { throw new AssertionError(t); });
        assertEquals(Collections.singletonList("modules/rubies.yml"), done);
        String now = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertTrue(now, now.contains("name: \"Аметисты\"\r\n") && now.contains("symbol: \"✦\"\r\n") && now.startsWith("# Аметисты: вторая"));
        assertTrue("his own colour stays", now.contains("color: \"#FF0000\"\r\n"));
        assertTrue("his own line stays", now.contains("# my own note about рубины"));
        assertTrue("a second time nothing to do", LineUpgrade.run(dir.getRoot(), table(), t -> { }).isEmpty());
    }

    @Test
    public void theBundledFilesHaveNoOldLineLeft() throws Exception {
        Map<String, Map<String, String>> all = LineUpgrade.parse(table());
        assertFalse(all.isEmpty());
        for (Map.Entry<String, Map<String, String>> e : all.entrySet()) {
            InputStream in = getClass().getClassLoader().getResourceAsStream(e.getKey());
            String text = new Scanner(in, "UTF-8").useDelimiter("\\A").next();
            assertSame(e.getKey(), text, LineUpgrade.apply(text, e.getValue()));
            for (String now : e.getValue().values()) {
                assertTrue(e.getKey() + ": " + now, text.contains(now));
            }
        }
    }
}
