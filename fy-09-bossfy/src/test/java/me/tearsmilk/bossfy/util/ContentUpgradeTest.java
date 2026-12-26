package me.tearsmilk.bossfy.util;

import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.content.ContentModule;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A server that already has files of the first version. */
public class ContentUpgradeTest {

    private final String bosses = file("src/main/resources/bosses.yml");
    private final String rewards = file("src/main/resources/rewards.yml");
    private final String oldBosses = file("src/test/resources/bosses-v1.yml");
    private final String oldRewards = file("src/test/resources/rewards-v1.yml");

    private static String file(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    private static List<String> complaints(String text, int count) throws Exception {
        AbilityRegistry abilities = new AbilityRegistry();
        ContentModule.abilities(abilities);
        BossRegistry r = new BossRegistry(abilities);
        ContentModule.looks(null, r);
        Problems p = new Problems("ru_ru");
        r.load(yaml(text), p);
        assertEquals(count, r.all().size());
        return p.list();
    }

    @Test
    public void aFileNobodyTouchedIsReplaced() throws Exception {
        for (String eol : new String[] {"\n", "\r\n"}) {
            ContentUpgrade b = ContentUpgrade.of(oldBosses.replace("\n", eol), bosses);
            ContentUpgrade r = ContentUpgrade.of(oldRewards.replace("\n", eol), rewards);
            assertFalse(b.edited || r.edited);
            assertEquals(bosses, b.text);
            assertEquals(rewards, r.text);
        }
        assertNull(ContentUpgrade.of(bosses, bosses));
        assertNull(ContentUpgrade.of(rewards, rewards));
    }

    @Test
    public void anEditedFileGetsOnlyWhatIsNew() throws Exception {
        String own = oldBosses.replaceFirst("base: 400", "base: 4321").replace("  titans: {", "  # своя тема\n  titans: {") + "\n# конец моего файла\n";
        for (String eol : new String[] {"\n", "\r\n"}) {
            String mine = own.replace("\n", eol);
            ContentUpgrade up = ContentUpgrade.of(mine, bosses);
            assertTrue(up.edited);
            assertEquals(9, up.added.size());
            assertEquals(Collections.emptyList(), complaints(up.text, 56));
            YamlConfiguration a = yaml(mine);
            YamlConfiguration b = yaml(up.text);
            YamlConfiguration fresh = yaml(bosses);
            for (String key : a.getKeys(true)) {
                if (!a.isConfigurationSection(key)) {
                    assertEquals(key, a.get(key), b.get(key));
                }
            }
            for (String key : fresh.getConfigurationSection("bosses.kraken_caller").getKeys(true)) {
                if (!fresh.isConfigurationSection("bosses.kraken_caller." + key)) {
                    assertEquals(key, fresh.get("bosses.kraken_caller." + key), b.get("bosses.kraken_caller." + key));
                }
            }
            int at = 0; // every line of his is there, in its order
            String[] lines = up.text.split("\n", -1);
            for (String line : mine.split("\n", -1)) {
                while (at < lines.length && !lines[at].equals(line)) {
                    at++;
                }
                assertTrue("lost: " + line, at++ < lines.length || line.isEmpty());
            }
            assertEquals(eol.equals("\r\n"), up.text.split("\r\n", -1).length == lines.length);
            assertNull(ContentUpgrade.of(up.text, bosses));
        }
    }

    @Test
    public void editedRewardsGetTheTheme() throws Exception {
        ContentUpgrade up = ContentUpgrade.of(oldRewards.replaceFirst("pool: 1500", "pool: 7"), rewards);
        assertEquals(Collections.singletonList("themes.pirates"), up.added);
        YamlConfiguration y = yaml(up.text);
        assertEquals(7, y.getInt("default.money.pool"));
        assertEquals(yaml(rewards).getList("themes.pirates.items.list"), y.getList("themes.pirates.items.list"));
        assertTrue(up.text.contains("# Тому, кто нанёс последний удар."));
        assertNull(ContentUpgrade.of(up.text, rewards));
    }

    /** What the owner has already is his, and what he takes out later stays out. */
    @Test
    public void ownPiratesStayAndDeletedOnesDoNotComeBack() throws Exception {
        String own = "bosses:\n    Powder_Monkey:\n        theme: pirates\n        entity: COW\n        phases: [{at: 100, abilities: [{type: slam}]}]\n"
                + "\"themes\": \n    pirates: Мои\n    sea: Море\nother: 1";
        ContentUpgrade up = ContentUpgrade.of(own, bosses);
        assertEquals(7, up.added.size());
        YamlConfiguration y = yaml(up.text);
        assertEquals("Мои", y.getString("themes.pirates"));
        assertEquals("COW", y.getString("bosses.Powder_Monkey.entity"));
        assertFalse(y.contains("bosses.powder_monkey"));
        assertTrue(up.text.contains("\n    cannon_witch:\n      theme"));
        assertEquals(1, complaints(up.text, 8).size()); // only "other"
        y.set("bosses.cannon_witch", null);
        assertNull(ContentUpgrade.of(y.saveToString(), bosses));
    }

    @Test
    public void unusualFiles() throws Exception {
        String flow = "themes: {a: A}\nbosses: {x: {theme: a, entity: COW, phases: [{at: 100, abilities: [{type: slam}]}]}}\n";
        assertEquals(Collections.emptyList(), complaints(ContentUpgrade.of(flow, bosses).text, 9));
        String saved = yaml(oldBosses.replaceFirst("base: 400", "base: 401")).saveToString(); // written by another tool
        ContentUpgrade up = ContentUpgrade.of(saved, bosses);
        assertEquals(Collections.emptyList(), complaints(up.text, 56));
        assertEquals(401, yaml(up.text).getInt("bosses.cinder_smith.health.base"));
        assertEquals(8, complaintsFree(ContentUpgrade.of("", bosses).text));
        assertNull(ContentUpgrade.of("bosses: 5\n", bosses));
        assertNotNull(yaml(ContentUpgrade.of("default:\n  everyone: []", rewards).text).get("themes.pirates"));
        try {
            ContentUpgrade.of("bosses:\n  a: [", bosses);
            throw new AssertionError("a file with a mistake must stay");
        } catch (InvalidConfigurationException expected) {
            // reported by the reader
        }
    }

    private static int complaintsFree(String text) throws Exception {
        assertEquals(Collections.emptyList(), complaints(text, 8));
        return 8;
    }
}
