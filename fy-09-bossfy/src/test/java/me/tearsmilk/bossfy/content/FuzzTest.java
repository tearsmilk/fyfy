package me.tearsmilk.bossfy.content;

import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Whatever an admin writes into bosses.yml, it is reported; reading never throws and never runs into a bug. */
public class FuzzTest {

    private static final Object[] JUNK = {null, "", "many", -1, 0, 1e300, Double.NaN, Integer.MIN_VALUE, true, "  ", "5-3", "#GGGGGG", new ArrayList<>(Arrays.asList(1, "a", null)),
            new LinkedHashMap<>(), new ArrayList<>(), "AIR", "{boss}", "<gradient:#12>x", Long.MAX_VALUE, "100%", "1,5"};

    @SuppressWarnings("unchecked")
    private static Object spoil(Object o, Random r, double chance) {
        if (r.nextDouble() < chance) {
            return JUNK[r.nextInt(JUNK.length)];
        }
        if (o instanceof ConfigurationSection) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((ConfigurationSection) o).getValues(false).forEach((k, v) -> out.put(k, spoil(v, r, chance)));
            return out;
        }
        if (o instanceof Map) {
            Map<Object, Object> out = new LinkedHashMap<>();
            ((Map<Object, Object>) o).forEach((k, v) -> out.put(k, spoil(v, r, chance)));
            return out;
        }
        if (o instanceof List) {
            List<Object> out = new ArrayList<>();
            ((List<Object>) o).forEach(v -> out.add(spoil(v, r, chance)));
            return out;
        }
        return o;
    }

    @Test
    public void nonsenseIsReportedAndNeverCrashes() throws Exception {
        YamlConfiguration good = YamlConfiguration.loadConfiguration(new InputStreamReader(getClass().getResourceAsStream("/bosses.yml"), StandardCharsets.UTF_8));
        AbilityRegistry abilities = new AbilityRegistry();
        ContentModule.abilities(abilities);
        BossRegistry reg = new BossRegistry(abilities);
        ContentModule.looks(null, reg);
        int left = 0;
        for (int i = 0; i < 45; i++) {
            Random r = new Random(i);
            YamlConfiguration bad = new YamlConfiguration();
            double chance = i % 3 == 0 ? 0.002 : i % 3 == 1 ? 0.01 : 0.05;
            for (String part : new String[] {"themes", "bosses"}) {
                Object v;
                do {
                    v = spoil(good.get(part), r, chance);
                } while (!(v instanceof Map) || ((Map<?, ?>) v).isEmpty());
                bad.set(part, v);
            }
            YamlConfiguration read = new YamlConfiguration();
            read.loadFromString(bad.saveToString()); // as it comes from the disk
            Problems p = new Problems("en_en");
            reg.load(read, p);
            for (String line : p.list()) {
                assertFalse("seed " + i + ": " + line, line.contains("could not be read: "));
            }
            left += reg.all().size();
        }
        assertTrue(left > 0);
    }
}
