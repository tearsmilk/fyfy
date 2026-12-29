package me.tearsmilk.clanfy.util;

import me.tearsmilk.clanfy.ClanFyPlugin;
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

/** Files of the first jar, which had no deputies. */
public class UpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private String expected = "[]";

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private String upgrade(String name, String own) throws Exception {
        List<String> lost = new ArrayList<>();
        boolean texts = name.startsWith("messages");
        String key = texts ? "texts-version" : "file-version";
        File f = new File(dir.getRoot(), name);
        Files.writeString(f.toPath(), own);
        File copy = Upgrade.file(f, key, v -> Files.readString(new File("src/main/resources/old/" + v + "/" + name).toPath()), jar(name), !texts, lost, ClanFyPlugin::renamed);
        assertNotNull(copy);
        assertEquals("the old one is kept", own, Files.readString(copy.toPath()));
        assertNull("only once", Upgrade.file(f, key, v -> "", jar(name), true, lost, t -> t));
        assertEquals(expected, lost.toString());
        return Files.readString(f.toPath());
    }

    @Test
    public void untouchedFilesAreReplaced() throws Exception {
        for (String name : new String[] {"config.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/1/" + name)));
            assertEquals(name, jar(name), upgrade(name, jar("old/2/" + name)));
            if (name.startsWith("messages")) {
                assertEquals(name, jar(name), upgrade(name, jar("old/3/" + name)));
                assertEquals(name, jar(name), upgrade(name, jar("old/4/" + name)));
                assertEquals(name, jar(name), upgrade(name, jar("old/5/" + name)));
            }
        }
    }

    /** mode-session is mode-leader since version 4. */
    @Test
    public void aTextWithANewNameIsNotLost() throws Exception {
        String own = jar("old/3/messages_ru_ru.yml").replace("mode-session: \"Включена временно\"", "mode-session: \"Пока вождь тут\"");
        assertTrue(own.contains("вождь"));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("messages_ru_ru.yml", own));
        assertEquals("Пока вождь тут", y.getString("gui.lines.mode-leader"));
        assertTrue(y.getString("glow.mode-leader").contains("лидер в игре"));
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        String old = jar("old/1/config.yml");
        String own = old.replace("price: 5000000", "price: 42").replace("  3: {points: 2, coins: 150000}", "  3: {points: 9, coins: 150000}").replace("    pink: \"#F48FB1\"\n", "");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("config.yml", own));
        assertEquals(42, y.getInt("create.price"));
        assertEquals(9, y.getInt("levels.3.points"));
        assertEquals(150000, y.getInt("levels.3.coins"));
        assertTrue("a colour he has taken out stays out", !y.contains("armor.colors.pink"));
        assertEquals("the new part", 2, y.getInt("roles.deputies"));
        assertTrue(y.getBoolean("roles.deputy.invite"));
        expected = "[roles.deputy.color]"; // he is told that this is of no use any more
        y.loadFromString(upgrade("config.yml", jar("old/2/config.yml").replace("spend: true, withdraw: false, color: false", "spend: false, withdraw: false, color: true")));
        expected = "[]";
        assertTrue("the colour is only for the leader", !y.contains("roles.deputy.color") && !y.getBoolean("roles.deputy.spend") && y.getBoolean("roles.deputy.kick"));
        assertTrue(y.getBoolean("armor.shown-at-first"));
        assertTrue("a deputy may now", y.getBoolean("roles.deputy.pvp"));
        y.loadFromString(upgrade("messages_ru_ru.yml", jar("old/1/messages_ru_ru.yml").replace("cancelled: \"{#soft}Отменено.\"", "cancelled: \"Стоп: 1\"").replace("leader: \"Лидер\"", "leader: \"Вождь\"")));
        assertEquals("Стоп: 1", y.getString("confirm.cancelled"));
        assertEquals("Вождь", y.getString("role.leader"));
        assertEquals("Заместитель", y.getString("role.deputy"));
        assertTrue(y.getString("gui.members.member.kick").contains("Нажмите ПКМ"));
    }

    /** Window titles became darker: the palette colour changes only where the owner never set his own. */
    @Test
    public void darkerWindowTitlesOnlyWhereUntouched() throws Exception {
        assertEquals(jar("config.yml"), upgrade("config.yml", jar("old/3/config.yml")));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("config.yml", jar("old/3/config.yml")));
        assertEquals("#555555", y.getString("style.palette.window"));
        y.loadFromString(upgrade("config.yml", jar("old/3/config.yml").replace("window: \"#7F7F7F\"", "window: \"#123456\"")));
        assertEquals("#123456", y.getString("style.palette.window"));
    }
}
