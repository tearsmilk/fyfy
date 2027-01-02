package me.tearsmilk.skillsfy.engine;

import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SkillTest {

    private static final String FILE = "groups:\n  ores: [IRON_ORE, '*_DEBRIS']\nskills:\n  a:\n    max-level: 5\n    levels: {base: 10, add: 10, power: 1}\n"
            + "    points-every: 2\n    points: 3\n    sources:\n      - {type: break, tool: '*_PICKAXE', xp: {STONE: 1, 'WHEAT ripe': 4, '#ores': 6}}\n"
            + "  b:\n    max-level: 4\n    levels: [5, 7]\n";

    private static Map<String, Skill> book(String text, Problems problems) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return SkillBook.read(y, problems);
    }

    @Test
    public void levelsComeOutOfTheXp() throws Exception {
        Problems problems = new Problems("ru_ru");
        Skill a = book(FILE, problems).get("a");
        assertEquals(problems.list().toString(), 0, problems.list().size());
        assertEquals(150, a.total(5), 0); // 10 20 30 40 50
        int[] xp = {0, 9, 10, 29, 30, 60, 100, 149, 150, 9999};
        int[] level = {0, 0, 1, 1, 2, 3, 4, 4, 5, 5};
        for (int i = 0; i < xp.length; i++) {
            assertEquals("xp " + xp[i], level[i], a.level(xp[i]));
        }
        for (int l = 0; l <= 5; l++) {
            assertEquals(l, a.level(a.total(l)));
        }
        assertEquals(5, a.inLevel(15), 0);
        assertEquals(20, a.needed(1), 0);
        assertEquals(0.25, a.progress(15), 1e-9);
        assertEquals(1, a.progress(150), 0);
        assertEquals(6, a.points(1, 5)); // levels 2 and 4
        assertEquals(0, a.points(2, 3));
        assertEquals(0, a.points(5, 1));
    }

    @Test
    public void aListRepeatsItsLastLevel() throws Exception {
        Skill b = book(FILE, new Problems("ru_ru")).get("b");
        assertEquals(5 + 7 * 3, b.total(4), 0);
    }

    @Test
    public void sources() throws Exception {
        Source s = book(FILE, new Problems("ru_ru")).get("a").sources.get(Source.Type.BREAK).get(0);
        assertEquals(6, s.xp.get("IRON_ORE"), 0);
        assertEquals(6, s.xp.get("ANCIENT_DEBRIS"), 0);
        assertEquals(4, s.xp.get("WHEAT RIPE", "WHEAT"), 0);
        assertEquals(0, s.xp.get("WHEAT"), 0);
        assertTrue(s.tool.has("STONE_PICKAXE"));
        assertFalse(s.tool.has("AIR"));
    }

    @Test
    public void mistakesAreReportedAndTheRestWorks() throws Exception {
        Problems problems = new Problems("ru_ru");
        Map<String, Skill> all = book("skills:\n  a:\n    color: red\n    levels: {base: -5}\n    sources:\n      - {type: brake, xp: 1}\n      - {type: kill, xp: {'#no': 1, COW: x, PIG: 2}}\n  c: 5\n", problems);
        assertEquals(problems.list().toString(), 6, problems.list().size());
        assertEquals(2, all.get("a").sources.get(Source.Type.KILL).get(0).xp.get("PIG"), 0);
        assertTrue(all.get("a").total(1) > 0);
    }

    @Test
    public void theMostExactWordWins() {
        Map<String, Double> lines = new HashMap<>();
        lines.put("*", 1.0);
        lines.put("*_ORE", 2.0);
        lines.put("DEEPSLATE_*_ORE", 3.0);
        lines.put("#g", 4.0);
        lines.put("coal_ore", 5.0);
        List<String> unknown = new ArrayList<>();
        Keys k = new Keys(lines, Collections.singletonMap("G", Arrays.asList("gold_ore", "COAL_ORE")), unknown);
        assertEquals(5, k.get("COAL_ORE"), 0);
        assertEquals(4, k.get("GOLD_ORE"), 0);
        assertEquals(3, k.get("DEEPSLATE_IRON_ORE"), 0);
        assertEquals(2, k.get("IRON_ORE"), 0);
        assertEquals(1, k.get("DIRT"), 0);
        assertFalse(Keys.matches("AB*BA", "ABA"));
        assertTrue(Keys.matches("*A*A*", "XAYA"));
        assertFalse(Keys.matches("STONE", "STONES"));
    }

    /** The short forms the bundled skills.yml uses. */
    @Test
    public void shortForms() throws Exception {
        Problems problems = new Problems("ru_ru");
        Skill a = book("groups:\n  logs: ['*_STEM', OAK_LOG, '!MELON_STEM']\n  crops: [WHEAT, COCOA]\n  axes: ['*_AXE']\nskills:\n  a:\n    sources:\n"
                + "      - {type: break, ripe: true, xp: {'#crops': 4, COCOA: 6}}\n      - {type: break, xp: {'#logs': 5}}\n      - {type: hurt, xp: {FALL: 6}}\n"
                + "      - {type: hurt, xp: {ENTITY_ATTACK: 4, '*': 1}}\n      - {type: damage, weapon: projectile, xp: 1}\n      - {type: kill, weapon: '#axes', xp: 1}\n", problems).get("a");
        assertEquals(problems.list().toString(), 0, problems.list().size());
        List<Source> b = a.sources.get(Source.Type.BREAK);
        assertEquals(4, b.get(0).xp.get("WHEAT RIPE", "WHEAT"), 0);
        assertEquals(6, b.get(0).xp.get("COCOA RIPE", "COCOA"), 0);
        assertEquals(0, b.get(0).xp.get("WHEAT"), 0);
        assertEquals(5, b.get(1).xp.get("CRIMSON_STEM"), 0);
        assertEquals(0, b.get(1).xp.get("MELON_STEM"), 0);
        assertEquals(6, a.sources.get(Source.Type.FALL).get(0).xp.get("FALL"), 0);
        assertEquals(4, a.sources.get(Source.Type.HURT).get(0).xp.get("ZOMBIE", "MONSTERS", "ENTITY_ATTACK"), 0);
        assertEquals(1, a.sources.get(Source.Type.HURT).get(0).xp.get("ZOMBIE", "MONSTERS", "THORNS"), 0);
        assertEquals(Source.With.PROJECTILE, a.sources.get(Source.Type.DAMAGE).get(0).with);
        assertEquals(Source.With.MELEE, a.sources.get(Source.Type.KILL).get(0).with);
        assertTrue(a.sources.get(Source.Type.KILL).get(0).tool.has("IRON_AXE"));
    }
}
