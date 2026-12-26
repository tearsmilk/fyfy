package me.tearsmilk.kitfy.importer;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Invented kits in the shape other plugins write; the items stay plain maps here, a server makes them. */
public class FolderImportTest {

    private static final String HERO = "Name: Hero\nCooldown: 57600\nPermission: old.kits.hero\nFirstTimeJoinKit: false\nOneTimeUse: true\nInventory:\n"
            + "  Main:\n  - &a\n    ==: org.bukkit.inventory.ItemStack\n    v: 4189\n    type: STONE\n    amount: 3\n    meta:\n      ==: ItemMeta\n      meta-type: UNSPECIFIC\n"
            + "      display-name: 'a ==: b'\n  - null\n  - *a\n  Armor:\n  - ==: org.bukkit.inventory.ItemStack\n    v: 4189\n    type: IRON_BOOTS\nOdd: 5\n";

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private void write(String name, String text) throws Exception {
        File f = new File(dir.getRoot(), name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void aFolderOfKits() throws Exception {
        UUID ann = new UUID(1, 1);
        write("Kits/hero.yml", HERO);
        write("Kits/broken.yml", "404: Not Found\n: [");
        write("Kits/bad name.yml", HERO.replace("Name: Hero", "Name: 'Two Words'"));
        write("config.yml", "portable-kits:\n  kits:\n    hero: {badge: X, color: '&c', display-name: ''}\n    ghost: {badge: Y}\n");
        write("Cooldowns.yml", "Cooldowns:\n  " + ann + ":\n    Hero: 1700000000\n    nobody: 5\n");
        assertTrue(FolderImport.fits(dir.getRoot()));
        Found all = FolderImport.read(dir.getRoot());
        assertEquals(1, all.kits.size());
        Found.One k = all.kits.get(0);
        assertEquals("hero", k.id);
        assertEquals("16h", k.settings.get("cooldown"));
        assertEquals(true, k.settings.get("one-time"));
        assertEquals(false, k.settings.get("first-join"));
        assertEquals(Arrays.asList("old.kits.hero"), k.settings.get("permissions"));
        assertEquals("X", k.settings.get("bundle.badge"));
        assertFalse("all bundles look the same", k.settings.containsKey("bundle.color"));
        assertFalse(k.settings.containsKey("bundle.name"));
        assertEquals(3, k.items.size());
        assertEquals("an empty place keeps the others where they were", 2, k.items.get(1).slot);
        assertEquals(36, k.items.get(2).slot);
        assertEquals(1, k.notes.size());
        String notes = all.notes.toString();
        assertTrue(notes, notes.contains("broken.yml") && notes.contains("two words") && notes.contains("ghost"));
        assertEquals(1, all.used.size());
        assertEquals(ann, all.used.get(0).player);
        assertEquals("hero", all.used.get(0).kit);
        assertEquals(1700000000000L, all.used.get(0).time);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void itemsStayAsTheyAreWritten() throws Exception {
        Map<String, Object> y = RawYaml.read(HERO);
        List<Object> main = (List<Object>) ((Map<String, Object>) y.get("Inventory")).get("Main");
        assertTrue(RawYaml.isItem(main.get(0)));
        assertEquals("text in quotes is not a type", "a ==: b", ((Map<String, Object>) ((Map<String, Object>) main.get(0)).get("meta")).get("display-name"));
        assertEquals(main.get(0), main.get(2));
        assertEquals("ItemMeta", ((Map<String, Object>) ((Map<String, Object>) main.get(0)).get("meta")).get("=="));
    }

    /** Every way somebody writes where the kits are. */
    @Test
    public void placesOfKits() throws Exception {
        write("plugins/OldKits/Kits/hero.yml", HERO);
        write("plugins/Essentials/kits.yml", "kits: {}\n");
        write("plugins/Other/config.yml", "a: 1\n");
        File plugins = new File(dir.getRoot(), "plugins");
        File old = new File(plugins, "OldKits").getAbsoluteFile();
        for (String way : new String[] {"OldKits", "oldkits", "OldKits/", "OldKits/Kits", "plugins/OldKits", "plugins/OldKits/", "plugins/OldKits/Kits", "./plugins/OldKits/Kits/",
                "plugins\\OldKits\\Kits", "\"plugins/OldKits\"", old.getPath(), old.getPath() + "/Kits"}) {
            assertEquals(way, old, Importer.resolve(plugins, way));
        }
        assertEquals(new File(plugins, "Essentials"), Importer.resolve(plugins, "plugins/Essentials/kits.yml"));
        assertEquals("nothing there: named once, not plugins/plugins", new File(plugins, "Nobody"), Importer.resolve(plugins, "plugins/Nobody"));
        assertEquals(new File(plugins, "Other"), Importer.resolve(plugins, "Other"));
        assertFalse(FolderImport.fits(Importer.resolve(plugins, "Other")));
    }

    /** The table of the jar: every category it names has a text and an icon. */
    @Test
    public void categoriesByName() throws Exception {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        YamlConfiguration texts = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages_ru_ru.yml"));
        ConfigurationSection table = config.getConfigurationSection("import.categories");
        assertEquals("donate", Importer.category(table, "zeus"));
        assertEquals("media", Importer.category(table, "tiktok+"));
        assertEquals("special", Importer.category(table, "pvp+"));
        assertEquals("other", Importer.category(table, "nobody"));
        assertEquals("other", Importer.category(null, "zeus"));
        for (String id : table.getKeys(false)) {
            assertTrue(id, texts.isString("categories." + id) && config.isString("categories." + id + ".icon"));
        }
    }

    @Test
    public void otherFoldersAreLeftAlone() throws Exception {
        write("Kits/readme.yml", "a: 1\n");
        assertFalse(FolderImport.fits(dir.getRoot()));
    }
}
