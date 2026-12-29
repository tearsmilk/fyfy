package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.util.Upgrade;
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
import static org.junit.Assert.assertTrue;

/** "/ah sell <цена>" is the price of all now: texts the owner never touched get the new words, his own stay. */
public class MarketTextsUpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static String jar(String name) throws java.io.IOException {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private String upgrade(String name, String own) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.writeString(f.toPath(), own);
        List<String> lost = new ArrayList<>();
        assertNotNull(name, Upgrade.file(f, "texts-version", v -> jar("old/" + v + "/" + name), jar(name), false, lost, t -> t));
        assertTrue(lost.toString(), lost.isEmpty());
        return Files.readString(f.toPath());
    }

    @Test
    public void untouchedTextsBecomeTheNewOnes() throws Exception {
        for (String name : new String[] {"commands_ru_ru.yml", "commands_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/1/" + name)));
        }
        for (String name : new String[] {"market_ru_ru.yml", "market_en_en.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/2/" + name)));
        }
    }

    @Test
    public void hisOwnLineStays() throws Exception {
        String own = jar("old/2/messages_ru_ru.yml").replace("\"{#bar}┃ {#accent}/ah sell <цена за 1 шт.>\"", "\"{#bar}┃ {#accent}/ah sell <моя цена>\"");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("messages_ru_ru.yml", own));
        assertTrue(String.join("\n", y.getStringList("gui.main.help.lore")).contains("<моя цена>"));
        YamlConfiguration m = new YamlConfiguration();
        m.loadFromString(upgrade("market_ru_ru.yml", jar("old/2/market_ru_ru.yml")));
        assertTrue(m.getString("market.too-cheap").contains("{least}"));
    }
}
