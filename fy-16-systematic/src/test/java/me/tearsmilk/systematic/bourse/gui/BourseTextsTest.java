package me.tearsmilk.systematic.bourse.gui;

import me.tearsmilk.systematic.bourse.Bourse;
import me.tearsmilk.systematic.util.Messages;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The texts of the exchange menus: both languages, every reason, grey window titles, short lines. */
public class BourseTextsTest {

    private static YamlConfiguration texts(String lang) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/messages_" + lang + ".yml"));
    }

    @Test
    public void bothLanguagesHaveTheSameKeys() {
        for (String menu : new String[] {"bourse", "bourse-mine", "bourse-sell", "bourse-buy"}) {
            Set<String> ru = texts("ru_ru").getConfigurationSection("gui." + menu).getKeys(true);
            Set<String> en = texts("en_en").getConfigurationSection("gui." + menu).getKeys(true);
            assertEquals(menu, ru, en);
        }
    }

    @Test
    public void everyReasonHasALine() {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            for (Bourse.Result r : Bourse.Result.values()) {
                assertNotNull(lang + " " + r, texts(lang).getString("gui.bourse.why." + r.name().toLowerCase(Locale.ROOT).replace('_', '-')));
            }
        }
    }

    @Test
    public void windowTitlesArePlainGrey() {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            for (String menu : new String[] {"bourse", "bourse-mine", "bourse-sell", "bourse-buy"}) {
                String t = texts(lang).getString("gui." + menu + ".title");
                assertTrue(t, t.startsWith("&#555555") && !t.contains("<") && !t.contains("&l") && t.indexOf('&', 1) < 0);
            }
        }
    }

    @Test
    public void pluralsOfCredits() {
        String line = texts("ru_ru").getStringList("gui.bourse-sell.order.lore").get(2);
        assertTrue(Messages.plurals(line, "n", "1").endsWith("кредит"));
        assertTrue(Messages.plurals(line, "n", "3").endsWith("кредита"));
        assertTrue(Messages.plurals(line, "n", "25").endsWith("кредитов"));
    }

    @Test
    public void theBuyHelpSaysTheHoursOfTheSettings() {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            String help = String.join("\n", texts(lang).getStringList("gui.bourse-buy.help.lore"));
            assertTrue(lang, help.contains("{hours}") && !help.contains("48"));
        }
    }
}
