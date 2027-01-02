package me.tearsmilk.bossfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConfigUpgradeTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    @Test
    public void theFirstReleaseTurnsOnlyArenaPvpOff() throws Exception {
        String now = new String(Files.readAllBytes(Paths.get("src/main/resources/config.yml")), StandardCharsets.UTF_8);
        assertNull(ConfigUpgrade.upgrade(now));
        assertFalse(yaml(now).getBoolean("arena.pvp"));
        String old = now.replace("config-version: 2\n", "").replaceFirst("  pvp: false\n", "  pvp: true\n").replace("max-guards: 16", "max-guards: 7");
        assertTrue(yaml(old).getBoolean("arena.pvp"));
        for (String text : new String[]{old, old.replace("\n", "\r\n")}) {
            String next = ConfigUpgrade.upgrade(text);
            YamlConfiguration a = yaml(text);
            YamlConfiguration b = yaml(next);
            assertFalse(b.getBoolean("arena.pvp"));
            assertEquals(2, b.getInt("config-version"));
            assertNull(ConfigUpgrade.upgrade(next));
            a.set("arena.pvp", false);
            a.set("config-version", 2);
            for (String key : a.getKeys(true)) {
                assertEquals(key, String.valueOf(a.get(key)).replaceAll("@\\w+|MemorySection.*", ""), String.valueOf(b.get(key)).replaceAll("@\\w+|MemorySection.*", ""));
            }
            assertEquals(a.getKeys(true).size(), b.getKeys(true).size());
        }
    }

    @Test
    public void otherPvpSettingsStay() {
        String text = "arena:\n  max-size: 5\nprotection:\n  pvp: true";
        assertTrue(ConfigUpgrade.upgrade(text).startsWith(text));
    }
}
