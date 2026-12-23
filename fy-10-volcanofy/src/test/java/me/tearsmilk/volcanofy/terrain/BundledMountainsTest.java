package me.tearsmilk.volcanofy.terrain;

import me.tearsmilk.volcanofy.util.Params;
import me.tearsmilk.volcanofy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The kinds of volcanoes.yml are written without mistakes and are really different. */
public class BundledMountainsTest {

    @Test
    public void allKindsAreGoodOnTheOldestServer() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new InputStreamReader(getClass().getResourceAsStream("/volcanoes.yml"), StandardCharsets.UTF_8));
        ConfigurationSection all = yaml.getConfigurationSection("volcanoes");
        Problems problems = new Problems("ru_ru");
        Set<Shape> shapes = new HashSet<>();
        for (String id : all.getKeys(false)) {
            Params p = new Params(all.getConfigurationSection(id + ".mountain"), id, problems);
            MountainSpec s = MountainSpec.read(p);
            p.finish();
            shapes.add(s.shape);
            MountainSpec small = s.scaled(0.5);
            assertTrue(id, small.reach() < s.reach() && small.height() < s.height());
        }
        assertEquals(Collections.emptyList(), problems.list());
        assertTrue(shapes.size() >= 8);
    }

    @Test
    public void everyKindHasTwoWaysOutOfTheCrater() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new InputStreamReader(getClass().getResourceAsStream("/volcanoes.yml"), StandardCharsets.UTF_8));
        ConfigurationSection all = yaml.getConfigurationSection("volcanoes");
        java.util.Map<String, Integer> bad = new java.util.TreeMap<>();
        for (String id : all.getKeys(false)) {
            MountainSpec full = MountainSpec.read(new Params(all.getConfigurationSection(id + ".mountain"), id, new Problems("ru_ru")));
            for (double size : new double[]{1, 0.8, 0.62}) {
                MountainSpec s = full.scaled(size);
                for (long seed = 1; seed <= 12; seed++) {
                    String trap = PlanTest.trap(s.plan(new PlanTest.Hills(seed % 3 * 3), seed), s.radius);
                    if (trap != null) {
                        bad.merge(id + " " + size + ": " + trap, 1, Integer::sum);
                    }
                }
            }
        }
        assertEquals(Collections.emptyMap(), bad);
    }

    @Test
    public void mistakesAreNamedAndSurvived() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("shape", "pyramid");
        yaml.set("radius", 900);
        yaml.set("blocks.core", java.util.Arrays.asList("SAND", "CHEST 3", "NO_SUCH_BLOCK", "STONE 2"));
        yaml.set("blocks.low", Collections.singletonList("TORCH"));
        yaml.set("blocks.lake", Collections.singletonList("WATER"));
        Problems problems = new Problems("ru_ru");
        MountainSpec s = MountainSpec.read(new Params(yaml, "test", problems));
        assertEquals(problems.list().toString(), 6, problems.list().size());
        assertEquals(Shape.CONE, s.shape);
        assertEquals(32, s.radius);
        assertEquals(Collections.singletonList("STONE"), s.style.look.get(Role.CORE).names());
        assertEquals(Collections.singletonList("WATER"), s.style.look.get(Role.LAKE).names());
        assertTrue(s.style.look.get(Role.LOW).names().size() > 1);
    }
}
