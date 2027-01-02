package me.tearsmilk.rainfy;

import me.tearsmilk.rainfy.action.StepParser;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.core.Rarity;
import me.tearsmilk.rainfy.util.Conf;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The bundled rain files: readable, translated into both languages, every rarity is there. */
public class BundledRainsTest {

    private static final File DIR = new File("src/main/resources");

    @Test
    public void filesAreCompleteAndTranslated() throws Exception {
        YamlConfiguration ru = load("lang/rains_ru_ru.yml");
        YamlConfiguration en = load("lang/rains_en_en.yml");
        assertEquals(ru.getKeys(true), en.getKeys(true));
        Set<String> used = new HashSet<>();
        Set<Rarity> rarities = new HashSet<>();
        File[] files = new File(DIR, "rains").listFiles();
        assertNotNull(files);
        assertTrue(files.length >= 12);
        for (File f : files) {
            Matcher m = Pattern.compile("\\{lang:([^}]+)}")
                    .matcher(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*#.*$", ""));
            while (m.find()) {
                assertTrue(f.getName() + " " + m.group(1), ru.isString(m.group(1)) && en.isString(m.group(1)));
                used.add(m.group(1));
            }
            YamlConfiguration yaml = load("rains/" + f.getName());
            Rarity rarity = Rarity.byKey(yaml.getString("rarity"));
            assertNotNull(f.getName(), rarity);
            rarities.add(rarity);
            List<String> problems = new ArrayList<>();
            Conf triggers = Conf.of(yaml, t -> t).sub("triggers");
            for (String key : triggers.map().keySet()) {
                assertNotNull(f.getName() + " " + key, Trigger.byKey(key));
                for (Object block : triggers.list(key)) {
                    Conf c = Conf.from(block);
                    new StepParser(problems::add).list(c.has("every") || c.has("at") ? c.raw("do") : block, f.getName() + " " + key);
                }
            }
            assertTrue(problems.toString(), problems.isEmpty());
        }
        assertEquals(Rarity.values().length, rarities.size());
        for (String key : ru.getKeys(true)) {
            assertTrue("unused text " + key, !ru.isString(key) || used.contains(key));
        }
    }

    private static YamlConfiguration load(String name) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(new File(DIR, name));
        return yaml;
    }
}
