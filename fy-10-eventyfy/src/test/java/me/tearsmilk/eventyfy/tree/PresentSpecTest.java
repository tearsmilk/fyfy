package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Params;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PresentSpecTest {

    private final Problems problems = new Problems("ru_ru");

    private PresentSpec read(ConfigurationSection s) {
        Params p = new Params(s, "test", problems);
        PresentSpec out = PresentSpec.read(p);
        p.finish();
        return out;
    }

    private PresentSpec read(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return read(y);
    }

    /** Every tree of the jar: no mistake, its lists exist, its blocks exist on 1.16.5. */
    @Test
    public void bundledTreesAreGood() {
        YamlConfiguration trees = YamlConfiguration.loadConfiguration(new File("src/main/resources/trees.yml"));
        ConfigurationSection tables = YamlConfiguration.loadConfiguration(new File("src/main/resources/loot.yml")).getConfigurationSection("tables");
        List<String> bad = new ArrayList<>();
        int found = 0;
        for (String id : trees.getConfigurationSection("trees").getKeys(false)) {
            ConfigurationSection s = trees.getConfigurationSection("trees." + id + ".presents");
            assertTrue(id + " has no presents", s != null && s.isConfigurationSection("tiers"));
            PresentSpec spec = read(s);
            found++;
            for (String t : spec.tables()) {
                if (!tables.isConfigurationSection(t)) {
                    bad.add(id + ": loot " + t);
                }
            }
            List<String> blocks = new ArrayList<>(Arrays.asList(spec.big.block, spec.big.fly, spec.bow));
            spec.tiers.forEach(t -> blocks.addAll(Arrays.asList(t.block, t.fly)));
            for (String b : blocks) {
                Material m = Compat.material(b);
                if (m == null || !m.isBlock()) {
                    bad.add(id + ": block " + b);
                }
            }
            assertEquals(id, 3, spec.tiers.size());
            assertEquals(id, 1, spec.tiers.stream().mapToDouble(spec::share).sum(), 1e-9);
            assertTrue(id + " plays nothing", spec.melody.stream().anyMatch(n -> n != null));
        }
        assertEquals(Collections.emptyList(), bad);
        assertEquals(problems.toString(), 0, problems.list().size());
        assertTrue(found >= 3);
    }

    @Test
    public void emptyBlockGivesTheUsualTree() throws Exception {
        PresentSpec s = read("{}");
        assertEquals(Arrays.asList("tree_common", "tree_rare", "tree_epic", "tree_big"), new ArrayList<>(s.tables()));
        assertTrue(s.burst);
        assertEquals(60, s.tiers.get(0).open);
        assertEquals(400, s.big.open);
        assertEquals(0, problems.list().size());
    }

    @Test
    public void ownTierAndMistakes() throws Exception {
        PresentSpec s = read("give: Opener\ntiers:\n  Coal: {weight: 5, loot: MINE, open-seconds: 1}\nbells: {melody: '3 - 25 24'}\nwavez: 3");
        assertEquals("coal", s.tiers.get(0).id);
        assertEquals("mine", s.tiers.get(0).loot);
        assertEquals(20, s.tiers.get(0).open);
        assertEquals(1, s.tiers.size());
        assertTrue(!s.burst);
        assertEquals(Arrays.asList(3, null, null, 24), s.melody);
        assertEquals(problems.list().toString(), 2, problems.list().size()); // the note 25 and "wavez"
    }

    @Test
    public void tiersComeByWeight() throws Exception {
        PresentSpec s = read("tiers: {a: {weight: 1}, b: {weight: 3}, c: {weight: 0}}");
        Random r = new Random(5);
        int[] n = new int[3];
        for (int i = 0; i < 8000; i++) {
            n[s.tiers.indexOf(s.pick(r))]++;
        }
        assertEquals(2000, n[0], 200);
        assertEquals(0, n[2]);
        assertNull(read("tiers: {a: {weight: 0}}").pick(r));
    }
}
