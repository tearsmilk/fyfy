package me.tearsmilk.relogfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConfigUpgradeTest {

    private static final String RULE = "    pearl: {item: ENDER_PEARL, seconds: 16}\n";

    private static String bundled() throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/resources/config.yml")), StandardCharsets.UTF_8);
    }

    /** The config.yml of the first release, with something of the owner in it. */
    private static String first(String pearl) throws Exception {
        String now = bundled();
        String old = now.replaceFirst("(?s)\n# Версия файла.*", "").replace("    elytra: false  ", "    elytra: true  ")
                .replaceFirst("    # Жемчуг Края[^\n]*\n    # pearl:[^\n]*\n", pearl).replace("  seconds: 20\n", "  seconds: 33   # мой бой\n");
        assertTrue(old.contains(pearl) && old.contains("elytra: true"));
        assertNotEquals(now, old);
        return old;
    }

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    @Test
    public void theNewFileIsUpToDate() throws Exception {
        assertNull(ConfigUpgrade.upgrade(bundled()));
        assertFalse(yaml(bundled()).getBoolean("combat.movement.elytra", true));
        assertFalse(yaml(bundled()).contains("combat.cooldowns.pearl"));
        assertTrue("the example works without its #", yaml(bundled().replace("    # pearl:", "    pearl:")).getInt("combat.cooldowns.pearl.seconds") == 16);
    }

    @Test
    public void oldDefaultsChangeAndNothingElse() throws Exception {
        for (String end : new String[] {"\n", "\r\n"}) {
            String text = first(RULE).replace("\n", end);
            String next = ConfigUpgrade.upgrade(text);
            YamlConfiguration y = yaml(next);
            assertFalse(y.getBoolean("combat.movement.elytra", true));
            assertEquals(0, y.getInt("combat.cooldowns.pearl.seconds", -5));
            assertEquals(20, y.getInt("combat.cooldowns.chorus.seconds"));
            assertEquals(2, y.getInt("config-version"));
            // the text is the same but for the two values and the lines at the end
            assertTrue(next.startsWith(text.replace("elytra: true ", "elytra: false ").replace("ENDER_PEARL, seconds: 16", "ENDER_PEARL, seconds: 0")));
            assertNull("only once", ConfigUpgrade.upgrade(next));
        }
    }

    @Test
    public void aRuleWrittenInLinesIsUnderstood() throws Exception {
        for (String rule : new String[] {"    pearl:\n      item: ENDER_PEARL\n      # было seconds: 5\n      seconds: 16 # пауза\n",
                "    pearl:   # жемчуг\n      seconds: 16\n      item: ender_pearl\n", "    pearl: { seconds: 16, item: ENDER_PEARL }\n"}) {
            String next = ConfigUpgrade.upgrade(first(rule));
            assertTrue(next, next.contains(rule.replace("seconds: 16", "seconds: 0")));
        }
    }

    @Test
    public void whatTheOwnerHasChosenStays() throws Exception {
        String own = first("    pearl: {item: ENDER_PEARL, seconds: 8}\n").replace("elytra: true ", "elytra: false ");
        assertTrue(ConfigUpgrade.upgrade(own).startsWith(own));
        String none = first("").replaceAll("(?m)^    elytra:.*\n", "");
        assertTrue(ConfigUpgrade.upgrade(none).startsWith(none));
        // turned on again after the update
        String later = ConfigUpgrade.upgrade(first(RULE)).replace("elytra: false ", "elytra: true ").replace("ENDER_PEARL, seconds: 0", "ENDER_PEARL, seconds: 16");
        assertNull(ConfigUpgrade.upgrade(later));
    }

    @Test
    public void theVeryFileOfTheFirstReleaseIsUpdated() throws Exception {
        String text = "combat:\n  movement:\n    elytra: true            # true - нельзя летать на элитрах\n    riptide: false\n  cooldowns:\n" + RULE + "    totem: {item: TOTEM_OF_UNDYING, seconds: 0}";
        YamlConfiguration y = yaml(ConfigUpgrade.upgrade(text));
        assertFalse(y.getBoolean("combat.movement.elytra", true));
        assertEquals(0, y.getInt("combat.cooldowns.pearl.seconds", -5));
        assertFalse(y.getBoolean("combat.movement.riptide", true));
    }

    @Test(expected = org.bukkit.configuration.InvalidConfigurationException.class)
    public void aConfigInAnotherEncodingIsNotRewritten() throws Exception {
        YamlFiles.text("# \u041f\u0440\u0438\u0432\u0435\u0442\n".getBytes("windows-1251"));
    }
}
