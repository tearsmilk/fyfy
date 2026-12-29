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

    /** The title after the nick and its line on the board, once; his own board stays as it is. */
    @Test
    public void titlesComeOnce() throws Exception {
        File modules = new File(dir.getRoot(), "modules");
        assertTrue(modules.mkdirs());
        File tab = new File(modules, "tab.yml");
        File mine = new File(modules, "chat.yml");
        Files.write(tab.toPath(), ("list:\r\n  name: \"{prefix}{name}{suffix}\"\r\nnames:\r\n  suffix: \"{suffix}\"\r\nboard:\r\n  lines:\r\n    - \"&7Ник: &f{name}\"\r\n"
                + "    - \"&7Группа: &f{group}\"\r\n    - \"\"\r\n").getBytes(StandardCharsets.UTF_8));
        Files.write(mine.toPath(), "    local: \"&e{name}: {text}\"\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(Collections.singletonList("modules/tab.yml"), LineUpgrade.run(dir.getRoot(), table(), t -> { throw new AssertionError(t); }));
        String now = new String(Files.readAllBytes(tab.toPath()), StandardCharsets.UTF_8);
        assertEquals("list:\r\n  name: \"{prefix}{name}{title_after}{suffix}\"\r\nnames:\r\n  suffix: \"{title_after}{suffix}\"\r\nboard:\r\n  lines:\r\n    - \"&7Ник: &f{name}\"\r\n"
                + "    - '&7Группа: &f{group}'\r\n    - \"&7Титул: {title}\"\r\n    - \"\"\r\n", now);
        assertTrue("a second start adds nothing", LineUpgrade.run(dir.getRoot(), table(), t -> { }).isEmpty());
        org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(tab);
        assertEquals(java.util.Arrays.asList("&7Ник: &f{name}", "&7Группа: &f{group}", "&7Титул: {title}", ""), y.getStringList("board.lines"));
        assertEquals("his own chat stays", "    local: \"&e{name}: {text}\"\n", new String(Files.readAllBytes(mine.toPath()), StandardCharsets.UTF_8));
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

    /** The window titles became darker: from the first grey and from the colours before it, only where they are untouched. */
    @Test
    public void darkerWindowTitles() throws Exception {
        File lang = new File(dir.getRoot(), "lang/ru_ru");
        assertTrue(lang.mkdirs());
        File f = new File(lang, "worlds.yml");
        Files.write(f.toPath(), ("  a:\n    title: \"&#7F7F7FПорталы\"\n  b:\n    title: \"Миры\"\n  c:\n    title: \"&cМои миры\"\n").getBytes(StandardCharsets.UTF_8));
        assertEquals(Collections.singletonList("lang/ru_ru/worlds.yml"), LineUpgrade.run(dir.getRoot(), table(), t -> { throw new AssertionError(t); }));
        assertEquals("  a:\n    title: \"&#555555Порталы\"\n  b:\n    title: \"&#555555Миры\"\n  c:\n    title: \"&cМои миры\"\n", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        assertTrue("a second time nothing to do", LineUpgrade.run(dir.getRoot(), table(), t -> { }).isEmpty());
    }
}
