package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.util.Values;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KitTest {

    private static Kit kit(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return new Kit("hero", y, new Values(y), null);
    }

    @Test
    public void theFileForNewKits() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new File("src/main/resources/kit.yml"));
        Values v = new Values(y);
        Kit k = new Kit("hero", y, v, null);
        assertTrue(v.problems().toString(), v.problems().isEmpty());
        assertEquals("kitfy.kit.hero", k.permission);
        assertEquals(0, k.rules.cooldown);
    }

    @Test
    public void timesAndPermissions() throws Exception {
        Kit k = kit("cooldown: 1d 4h\npermission: false\nlimit: {count: 2, period: 7d}");
        assertEquals(100_800_000L, k.rules.cooldown);
        assertEquals(604_800_000L, k.rules.period);
        assertNull(k.permission);
        assertEquals(0, kit("cooldown: soon").rules.cooldown);
    }
}
