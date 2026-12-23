package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.potion.PotionEffectType;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PerkBookTest {

    @BeforeClass
    public static void server() {
        me.tearsmilk.skillsfy.TestServer.start();
        int id = 1;
        for (java.lang.reflect.Field f : PotionEffectType.class.getFields()) {
            if (f.getType() == PotionEffectType.class) {
                PotionEffectType.registerPotionEffectType(new Named(id++, f.getName()));
            }
        }
    }

    /** The server brings the real ones, here only the names matter. */
    private static final class Named extends PotionEffectType {
        private final String name;

        Named(int id, String name) {
            super(id);
            this.name = name;
        }

        @Override
        public double getDurationModifier() {
            return 1;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean isInstant() {
            return false;
        }

        @Override
        public org.bukkit.Color getColor() {
            return org.bukkit.Color.RED;
        }
    }

    private static PerkBook read(String text, Problems problems) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException(e);
        }
        return PerkBook.read(y, Collections.singletonMap("ores", Arrays.asList("IRON_ORE")), "mining"::equals, problems);
    }

    private static final String GOOD = "perks:\n  a:\n    skill: mining\n    max-level: 3\n    description: ['{chance} and {2.percent}']\n"
            + "    effects:\n      - {type: extra-drop, chance: '5..15', when: {blocks: '#ores'}}\n      - {type: exp, percent: 7}\n";

    @Test
    public void bundledPerksHaveNoMistake() {
        YamlConfiguration skills = YamlConfiguration.loadConfiguration(new File("src/main/resources/skills.yml"));
        Map<String, List<String>> groups = new HashMap<>();
        skills.getConfigurationSection("groups").getKeys(false).forEach(k -> groups.put(k, skills.getStringList("groups." + k)));
        Set<String> ids = skills.getConfigurationSection("skills").getKeys(false);
        assertTrue(ids.size() >= 12);
        Problems problems = new Problems("ru_ru");
        PerkBook book = PerkBook.read(YamlConfiguration.loadConfiguration(new File("src/main/resources/perks.yml")), groups, ids::contains, problems);
        assertEquals(Collections.emptyList(), problems.list());
        assertTrue(book.all().size() >= 60);
        Set<String> skillsWithPerks = new HashSet<>();
        book.all().forEach(p -> {
            skillsWithPerks.add(p.node.skill);
            for (int n = 1; n <= p.node.max; n++) {
                String text = String.join(" ", p.lore(n));
                assertTrue(p.id() + ": " + text, !text.contains("{") && !text.contains("NaN"));
                assertTrue(p.id(), p.cost(n) > 0);
            }
        });
        assertEquals(new HashSet<>(ids), skillsWithPerks);
    }

    @Test
    public void numbersInTheDescription() {
        Problems problems = new Problems("ru_ru");
        Perk p = read(GOOD, problems).get("a");
        assertEquals(Collections.emptyList(), problems.list());
        assertEquals("5 and 7", p.lore(0).get(0));
        assertEquals("10 → 15 and 7", p.lore(2, 3).get(0));
    }

    @Test
    public void mistakesAreToldAndDoNotHurtOthers() {
        String[][] bad = {
                {"extra-drop, chance: '5..15'", "extra-dorp, chance: '5..15'", "extra-dorp"},
                {"chance: '5..15'", "chanse: 5", "chance is missing"},
                {"chance: '5..15'", "chance: many", "many"},
                {"chance: '5..15'", "chance: 5, colour: red", "colour"},
                {"{blocks: '#ores'}", "{blocks: '#stones'}", "stones"},
                {"{blocks: '#ores'}", "{moon: true}", "moon"},
                {"skill: mining", "skill: flying", "flying"},
                {"max-level: 3", "max-level: 0", "max-level"},
                {"{2.percent}", "{speed}", "{speed}"},
                {"max-level: 3", "max-level: 3\n    requires: {b: 1}", "b"},
        };
        for (String[] b : bad) {
            assertTrue(b[0], GOOD.contains(b[0]));
            Problems problems = new Problems("ru_ru");
            PerkBook book = read(GOOD.replace(b[0], b[1]) + "  z:\n    skill: mining\n    effects: [{type: magnet}]\n", problems);
            assertEquals(b[1] + problems.list(), 1, problems.list().size());
            assertTrue(problems.list().toString(), problems.list().get(0).contains(b[2]) && problems.list().get(0).contains("a"));
            assertNotNull(book.get("z"));
        }
        assertNull(read("{}", new Problems("ru_ru")).get("a"));
    }
}
