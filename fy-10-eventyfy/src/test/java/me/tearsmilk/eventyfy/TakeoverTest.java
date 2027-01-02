package me.tearsmilk.eventyfy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TakeoverTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private File old;
    private File now;

    @Before
    public void folders() throws IOException {
        old = temp.newFolder("VolcanoFy");
        now = new File(temp.getRoot(), "EventyFy");
    }

    private static String bundled(String name) {
        try {
            return new String(Files.readAllBytes(new File("src/main/resources", name).toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private boolean run() throws IOException {
        return new Takeover(now, TakeoverTest::bundled, Logger.getLogger("takeover")).run();
    }

    private void put(String name, String text) throws IOException {
        File f = new File(old, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private String text(String name) throws IOException {
        return new String(Files.readAllBytes(new File(now, name).toPath()), StandardCharsets.UTF_8);
    }

    private YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File(now, name));
    }

    private static Map<String, String> all(File folder) throws IOException {
        Map<String, String> out = new TreeMap<>();
        File[] files = folder.listFiles();
        for (File f : files == null ? new File[0] : files) {
            if (f.isDirectory()) {
                all(f).forEach((k, v) -> out.put(f.getName() + "/" + k, v));
            } else {
                out.put(f.getName(), Takeover.hash(Files.readAllBytes(f.toPath())) + f.lastModified());
            }
        }
        return out;
    }

    @Test
    public void nothingToTakeOver() throws IOException {
        Files.delete(old.toPath());
        assertFalse(run());
        assertFalse(now.exists());
    }

    @Test
    public void dataIsCopiedByteForByteAndTheOldFolderStays() throws IOException {
        byte[] land = new byte[5000];
        new java.util.Random(3).nextBytes(land);
        put("land/x.vol", "");
        Files.write(new File(old, "land/x.vol").toPath(), land);
        for (String f : Arrays.asList("stats.yml", "balances.yml", "rewards.log", "points.yml", "items.yml")) {
            put(f, "content: of " + f + "\n");
        }
        Map<String, String> before = all(old);
        assertTrue(run());
        assertEquals(before, all(old));
        assertArrayEquals(land, Files.readAllBytes(new File(now, "land/x.vol").toPath()));
        assertEquals("content: of balances.yml\n", text("balances.yml"));
        assertEquals(before.keySet(), all(now).keySet());
        assertFalse(new File(temp.getRoot(), "EventyFy.part").exists());
    }

    @Test
    public void onlyOnce() throws IOException {
        put("stats.yml", "a: 1\n");
        assertTrue(run());
        put("stats.yml", "a: 2\n");
        assertFalse(run());
        assertEquals("a: 1\n", text("stats.yml"));
    }

    @Test
    public void anEmptyFolderAndAnInterruptedCopyAreNoObstacle() throws IOException {
        put("stats.yml", "a: 1\n");
        assertTrue(now.mkdir());
        File part = temp.newFolder("EventyFy.part");
        Files.write(new File(part, "half.yml").toPath(), new byte[3]);
        assertTrue(run());
        assertEquals("a: 1\n", text("stats.yml"));
        assertFalse(new File(now, "half.yml").exists());
    }

    @Test
    public void newSettingsAreAddedToAChangedConfig() throws IOException {
        put("config.yml", "# mine\nconfig-version: 1\nlanguage: en_en # yes\nschedule:\n  enabled: false\n");
        assertTrue(run());
        String text = text("config.yml");
        assertTrue(text, text.startsWith("# mine\nconfig-version: 1\nlanguage: en_en # yes\nschedule:\n  enabled: false\n"));
        YamlConfiguration y = yaml("config.yml");
        assertFalse(y.getBoolean("schedule.enabled"));
        assertTrue(y.isConfigurationSection("events.tree"));
        assertEquals("en_en", y.getString("language"));
    }

    @Test
    public void newListsAreAddedInsideTheTablesWithTheIndentOfTheOwner() throws IOException {
        put("loot.yml", "tables:\n    common:\n        rolls: 9\n\n# the end\nother: 1\n");
        assertTrue(run());
        YamlConfiguration y = yaml("loot.yml");
        YamlConfiguration want = YamlConfiguration.loadConfiguration(new File("src/main/resources/loot.yml"));
        assertEquals(9, y.getInt("tables.common.rolls"));
        assertEquals(1, y.getInt("other"));
        assertEquals(want.getConfigurationSection("tables").getKeys(false), y.getConfigurationSection("tables").getKeys(false));
        assertEquals(want.get("tables.heart").toString().isEmpty(), y.get("tables.heart").toString().isEmpty());
        assertEquals(want.getConfigurationSection("tables.heart").getValues(true).keySet(), y.getConfigurationSection("tables.heart").getValues(true).keySet());
    }

    @Test
    public void aFileWithAMistakeIsLeftToTheOwner() throws IOException {
        String broken = "events: [\nlanguage: x\n";
        put("config.yml", broken);
        assertTrue(run());
        assertEquals(broken, text("config.yml"));
    }

    @Test
    public void theOwnPrefixStaysWithTheVolcanoes() throws IOException {
        put("messages_en_en.yml", "prefix: \"&4[Mine] \"\nstate:\n  none: x");
        put("messages_ru_ru.yml", "state:\n  none: y\n");
        assertTrue(run());
        assertEquals("&4[Mine] ", yaml("messages_en_en.yml").getString("prefixes.volcano"));
        assertEquals("&4[Mine] ", yaml("messages_en_en.yml").getString("prefix"));
        assertNull(yaml("messages_ru_ru.yml").getString("prefixes.volcano"));
    }

    @Test
    public void filesAsShippedAreReplacedByTheNewOnes() throws IOException {
        File jar = new File(System.getProperty("volcanofy.jar", "none"));
        org.junit.Assume.assumeTrue(jar.isFile());
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar)) {
            for (String f : Arrays.asList("config.yml", "loot.yml", "menus.yml", "messages_en_en.yml", "messages_ru_ru.yml", "volcanoes.yml")) {
                Files.copy(zip.getInputStream(zip.getEntry(f)), new File(old, f).toPath());
            }
        }
        put("stats.yml", "a: 1\n");
        assertTrue(run());
        assertArrayEquals(new String[] {"stats.yml"}, now.list());
    }
}
