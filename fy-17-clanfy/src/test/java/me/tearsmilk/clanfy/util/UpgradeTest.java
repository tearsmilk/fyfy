package me.tearsmilk.clanfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** This is the first version, so the next one is made up here. */
public class UpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private String upgrade(String name, String key, String own, String next) throws Exception {
        List<String> lost = new ArrayList<>();
        File f = new File(dir.getRoot(), name);
        Files.writeString(f.toPath(), own);
        File copy = Upgrade.file(f, key, v -> {
            assertEquals(1, v);
            return Files.readString(new File("src/main/resources/" + name).toPath());
        }, next, !name.startsWith("messages"), lost);
        assertNotNull(copy);
        assertEquals("the old one is kept", own, Files.readString(copy.toPath()));
        assertNull("only once", Upgrade.file(f, key, v -> "", next, true, lost));
        assertEquals("[]", lost.toString());
        return Files.readString(f.toPath());
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        String now = jar("config.yml");
        String next = now.replace("file-version: 1", "file-version: 2").replace("price: 15000", "price: 17000").replace("  warmup: 3", "  warmup: 3\n  something-new: 5");
        assertEquals("untouched: exactly the new one", next, upgrade("config.yml", "file-version", now, next));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("config.yml", "file-version", now.replace("price: 5000000", "price: 42").replace("  3: {points: 2, coins: 150000}", "  3: {points: 9, coins: 150000}").replace("    pink: \"#F48FB1\"\n", ""), next));
        assertEquals(42, y.getInt("create.price"));
        assertEquals(9, y.getInt("levels.3.points"));
        assertEquals(150000, y.getInt("levels.3.coins"));
        assertEquals(17000, y.getInt("clan-points.price"));
        assertEquals(5, y.getInt("points.something-new"));
        assertTrue("a colour he has taken out stays out", !y.contains("armor.colors.pink"));
    }

    @Test
    public void textsOfTheOwnerStay() throws Exception {
        String now = jar("messages_ru_ru.yml");
        String next = now.replace("texts-version: 1", "texts-version: 2").replace("name: \"{#main}Назад\"", "name: \"{#main}Обратно\"");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("messages_ru_ru.yml", "texts-version", now.replace("cancelled: \"{#soft}Отменено.\"", "cancelled: \"Стоп: 1\""), next));
        assertEquals("Стоп: 1", y.getString("confirm.cancelled"));
        assertEquals("{#main}Обратно", y.getString("gui.common.back.name"));
    }
}
