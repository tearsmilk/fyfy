package me.tearsmilk.bossfy.content;

import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.boss.AbilitySlot;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.PhaseType;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The bosses that come with the plugin. */
public class BundledBossesTest {

    private AbilityRegistry abilities;
    private BossRegistry bosses;
    private YamlConfiguration yaml;

    @Before
    public void registries() {
        abilities = new AbilityRegistry();
        ContentModule.abilities(abilities);
        bosses = new BossRegistry(abilities);
        ContentModule.looks(null, bosses);
        yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(getClass().getResourceAsStream("/bosses.yml"), StandardCharsets.UTF_8));
    }

    private List<String> load(String language) {
        Problems p = new Problems(language);
        bosses.load(yaml, p);
        return p.list();
    }

    @Test
    public void everyBossLoadsWithoutOneComplaint() {
        assertEquals(Collections.emptyList(), load("en_en"));
        assertEquals(Collections.emptyList(), load("ru_ru"));
        assertEquals(48, bosses.all().size());
        Map<String, Integer> themes = new HashMap<>();
        bosses.all().forEach(b -> themes.merge(b.theme, 1, Integer::sum));
        assertEquals(6, themes.size());
        themes.forEach((t, n) -> assertEquals(t, 8, (int) n));
    }

    @Test
    public void everyAbilityIsUsedAndNoTwoBossesFightAlike() {
        load("ru_ru");
        Set<String> used = new HashSet<>();
        Map<String, String> ways = new HashMap<>();
        for (BossType b : bosses.all()) {
            Set<String> own = new TreeSet<>();
            b.phases.forEach(p -> p.abilities.forEach(a -> own.add(a.type)));
            used.addAll(own);
            assertTrue(b.id + " can do only " + own, own.size() >= 2);
            String other = ways.put(own.toString(), b.id);
            assertTrue(b.id + " fights like " + other, other == null);
        }
        assertEquals(new TreeSet<>(abilities.types()), new TreeSet<>(used));
        assertTrue(used.size() >= 24);
    }

    @Test
    public void numbersFitTheTheme() {
        load("ru_ru");
        for (BossType b : bosses.all()) {
            boolean titan = b.theme.equals("titans");
            assertTrue(b.id + " health " + b.health, b.health >= (titan ? 1200 : 300) && b.health <= (titan ? 2000 : 1000));
            assertTrue(b.id, b.healthPerFighter > 0 && b.healthPerFighter < b.health && b.healthMax >= b.healthFor(20));
            assertTrue(b.id + " armour", b.armor <= 20);
            assertTrue(b.id + " attack", b.attackDamage <= (titan ? 12 : 9));
            assertTrue(b.id + " phases", b.phases.size() >= (titan ? 4 : 2));
            assertTrue(b.id, b.weight > 0 && b.core.getDouble("price") > 0 && b.loot != null && !b.looks.isEmpty());
            assertFalse(b.id, b.description.isEmpty() || b.name.equals(b.id) || b.texts.get("spawn") == null || b.texts.get("death") == null);
        }
    }

    /** Raw numbers of the file: no blow kills a healthy player without armour at once unless it is shared or can be hidden from. */
    @Test
    @SuppressWarnings("unchecked")
    public void blowsAndTimesAreSane() {
        ConfigurationSection all = yaml.getConfigurationSection("bosses");
        for (String id : all.getKeys(false)) {
            for (Map<?, ?> phase : all.getConfigurationSection(id).getMapList("phases")) {
                for (Map<?, ?> a : (List<Map<?, ?>>) phase.get("abilities")) {
                    String type = String.valueOf(a.get("type"));
                    List<Map<?, ?>> blows = new ArrayList<>(Collections.singletonList(a));
                    if (a.containsKey("steps")) {
                        blows.addAll((List<Map<?, ?>>) a.get("steps"));
                    }
                    for (Map<?, ?> b : blows) {
                        double damage = number(b, "damage", 0);
                        double max = type.equals("burden") ? 32 : type.equals("channel") || type.equals("glare") || type.equals("safe") ? 26 : 20;
                        assertTrue(id + " " + a, damage <= max);
                        if (type.equals("pools") || type.equals("trail") || type.equals("beam") || type.equals("spiral")) {
                            assertTrue(id + " " + a, damage <= 10);
                        }
                    }
                    if (!Boolean.TRUE.equals(a.get("on-enter")) && !type.equals("brand") && !type.equals("bond")) { // puddles may pile up a little
                        double free = type.equals("pools") ? 2 : 1;
                        assertTrue(id + ": is over later than it begins again: " + a,
                                number(a, "cooldown", 10) * free >= number(a, "time", 0) * (type.equals("burrow") ? number(a, "times", 1) : 1));
                    }
                }
            }
        }
    }

    private static double number(Map<?, ?> m, String key, double def) {
        return m.get(key) instanceof Number ? ((Number) m.get(key)).doubleValue() : def;
    }

    /** Every setting of every boss is written in both languages. */
    @Test
    public void bothLanguagesEverywhere() {
        int[] n = {0};
        texts("", yaml.getValues(false), n);
        assertTrue(n[0] > 400);
    }

    private static void texts(String path, Object o, int[] n) {
        if (o instanceof ConfigurationSection) {
            o = ((ConfigurationSection) o).getValues(false);
        }
        if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (m.containsKey("ru_ru") || m.containsKey("en_en")) {
                assertTrue(path + " " + m, m.size() == 2 && !String.valueOf(m.get("ru_ru")).isEmpty() && !String.valueOf(m.get("en_en")).isEmpty());
                assertFalse(path + ": dark grey is hard to read", m.toString().contains("&8"));
                assertFalse(path + ": the English text has Russian letters", String.valueOf(m.get("en_en")).matches("(?s).*[а-яА-Я].*"));
                n[0]++;
            }
            m.forEach((k, v) -> texts(path + "." + k, v, n));
        } else if (o instanceof List) {
            ((List<?>) o).forEach(v -> texts(path + "[]", v, n));
        }
    }

    @Test
    public void phasesBeginEarlierAndEarlier() {
        load("ru_ru");
        for (BossType b : bosses.all()) {
            double last = 2;
            for (PhaseType p : b.phases) {
                assertTrue(b.id, p.at < last && !p.abilities.isEmpty() && !p.name.isEmpty());
                last = p.at;
                for (AbilitySlot a : p.abilities) {
                    assertTrue(a.where, a.weight > 0);
                }
                assertTrue(b.id + ": something to do besides the opening", p.abilities.stream().anyMatch(a -> !a.onEnter));
            }
        }
    }
}
