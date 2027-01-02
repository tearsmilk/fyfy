package me.tearsmilk.yumi.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Texts of the first jar: window titles became plain grey, only where the owner never wrote his own. */
public class UpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private final List<String> lost = new ArrayList<>();

    private static String jar(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
    }

    private String upgrade(String name, String own) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.write(f.toPath(), own.getBytes(StandardCharsets.UTF_8));
        String before = jar("old/" + Upgrade.version(f, "texts-version") + "/" + name);
        File copy = Upgrade.file(f, "texts-version", before, jar(name), false, lost);
        assertNotNull(name, copy);
        assertEquals("the old one is kept", own, new String(Files.readAllBytes(copy.toPath()), StandardCharsets.UTF_8));
        assertNull("only once", Upgrade.file(f, "texts-version", before, jar(name), false, lost));
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void untouchedTextsAreReplaced() throws Exception {
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/1/" + name)));
        }
        assertTrue(lost.toString(), lost.isEmpty());
    }

    @Test
    public void ownTitlesAndTextsStay() throws Exception {
        String own = jar("old/1/messages_ru_ru.yml").replace("title: \"<gradient:{#deep}:{#dark}>Все группы</gradient>\"", "title: \"&cМои группы\"")
                .replace("prefix: \"", "prefix: \"!");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("messages_ru_ru.yml", own));
        assertEquals("&cМои группы", y.getString("gui.groups.title"));
        assertEquals("{#window}Игроки", y.getString("gui.main.title"));
        assertTrue(y.getString("prefix").startsWith("!"));
        assertEquals(2, y.getInt("texts-version"));
    }

    /** Window titles became darker: the palette colour of config.yml changes only where the owner never set his own. */
    @Test
    public void darkerWindowTitlesOnlyWhereUntouched() throws Exception {
        for (String own : new String[] {jar("old/1/config.yml"), jar("old/1/config.yml").replace("window: \"#7F7F7F\"", "window: \"#123456\"").replace("language: ru_ru", "language: en_en")}) {
            File f = new File(dir.getRoot(), "config.yml");
            Files.write(f.toPath(), own.getBytes(StandardCharsets.UTF_8));
            assertNotNull(Upgrade.file(f, "file-version", jar("old/1/config.yml"), jar("config.yml"), true, lost));
            assertNull("only once", Upgrade.file(f, "file-version", jar("old/1/config.yml"), jar("config.yml"), true, lost));
            String now = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(now);
            if (own.contains("#123456")) {
                assertEquals("#123456", y.getString("style.palette.window"));
                assertEquals("en_en", y.getString("language"));
            } else {
                assertEquals(jar("config.yml"), now);
                assertEquals("#555555", y.getString("style.palette.window"));
            }
            assertEquals(2, y.getInt("file-version"));
        }
        assertTrue(lost.toString(), lost.isEmpty());
    }
}
