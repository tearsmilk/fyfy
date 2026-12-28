package me.tearsmilk.buyerfy.trade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import me.tearsmilk.buyerfy.util.Upgrade;

/** The owner has the files of the previous jars: the new lines must come in, his own changes must stay. */
public class TradeUpgradeTest {

    static String read(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void textsOfThePreviousJarGetTheVolumeLines() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            String name = "trade_" + lang + ".yml";
            String old = read("old/trade/1/" + name);
            String own = old.replace("\"{#bad}Не получилось записать, ничего не изменилось.\"", "\"{#bad}Моя правка.\"")
                    .replace("\"{#bad}That could not be written down, nothing has changed.\"", "\"{#bad}My own text.\"");
            assertTrue("the test edits a line", !own.equals(old));
            List<String> lost = new ArrayList<>();
            String up = Upgrade.merge(own, old, read(name), false, lost);
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(up);
            assertEquals(2, y.getInt("texts-version"));
            String lore = String.join("\n", y.getStringList("menu.good.lore")) + String.join("\n", y.getStringList("menu.special.lore"));
            assertTrue(lang + " lore of goods: " + lore, lore.contains("Shift + ПКМ — увеличить объём") || lore.contains("Shift + right click — more volume"));
            assertTrue(lore.contains("{spent} / {limit}"));
            assertTrue(y.getString("volume-limit") != null && y.getString("volume-bought") != null && y.getString("volume-no-pebbles") != null);
            assertTrue("his line stays", up.contains("Моя правка.") || up.contains("My own text."));
            assertTrue(lost.toString(), lost.isEmpty());
        }
    }

    @Test
    public void settingsOfThePreviousJarGetTheVolumeBlock() throws Exception {
        String old = read("old/trade/1/trade.yml");
        String own = old.replace("  hours: 6\n", "  hours: 5\n");
        assertTrue(!own.equals(old));
        List<String> lost = new ArrayList<>();
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Upgrade.merge(own, old, read("trade.yml"), true, lost));
        assertEquals(2, y.getInt("file-version"));
        assertEquals(10000, y.getInt("extra-volume.coins"));
        assertEquals(16, y.getInt("extra-volume.limit"));
        assertEquals("coins", y.getString("extra-volume.mode"));
        assertEquals("his own hours stay", 5, y.getInt("ordinary.hours"));
        assertTrue(lost.toString(), lost.isEmpty());
    }

    @Test
    public void textsOfTheEarliestJarAreFirstBroughtToThePrevious() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            String name = "trade_" + lang + ".yml";
            String first = read("old/trade/0/" + name);
            String second = read("old/trade/1/" + name);
            assertEquals(second, Trade.earliest(first, first, second));
            assertNull("the previous file is left to the upgrade", Trade.earliest(second, first, second));
            assertNull("a new file is left alone", Trade.earliest(read(name), first, second));
            String up = Upgrade.merge(Trade.earliest(first, first, second), second, read(name), false, new ArrayList<String>());
            assertTrue(up.contains("{spent} / {limit}") && !up.contains("(ы)") && !up.contains("gizmo(s)"));
        }
    }

    /** The worth in coins behind the line about more volume is gone, also in the files he has; nothing else changes. */
    @Test
    public void theLineAboutMoreVolumeIsShorter() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            String now = read("trade_" + lang + ".yml");
            assertTrue(!now.contains("≈"));
            String before = now.replaceAll("(\\+\\{extra}.*)\"", "$1 {#soft}(≈ {coins})\"");
            assertEquals(2, before.split("≈", -1).length - 1);
            assertEquals("untouched: exactly the new file", now, Trade.withoutAbout(before, now));
            assertEquals("a second time nothing", now, Trade.withoutAbout(now, now));
            assertEquals("a file of Windows", now.replace("\n", "\r\n"), Trade.withoutAbout(before.replace("\n", "\r\n"), now));
            String first = before.substring(0, before.indexOf("≈")) + "~" + before.substring(before.indexOf("≈") + 1); // his own sign in one of the two
            String up = Trade.withoutAbout(first, now);
            assertTrue("his line stays", up.contains("(~ {coins})") && !up.contains("≈"));
            String other = before.replaceFirst("(?m)^off: .*$", "off: \"mine\"");
            assertEquals("other changes stay", now.replaceFirst("(?m)^off: .*$", "off: \"mine\""), Trade.withoutAbout(other, now));
        }
    }
}
