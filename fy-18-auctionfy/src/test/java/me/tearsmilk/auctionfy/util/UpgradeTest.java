package me.tearsmilk.auctionfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** This is the first version, so the next one is made up here. */
public class UpgradeTest {

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        String now = jar("config.yml");
        String next = now.replace("file-version: 1", "file-version: 2").replace("history-days: 30", "history-days: 30\nsomething-new: 5");
        List<String> lost = new ArrayList<>();
        assertEquals("untouched: exactly the new one", next, Upgrade.merge(now, now, next, true, lost));
        String own = now.replace("tax: 0", "tax: 5").replace("    hype: 25\n", "    hype: 40\n    king: 99\n").replace("forbidden: []", "forbidden: [BEDROCK, \"name:сфера\"]");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Upgrade.merge(own, now, next, true, lost));
        assertEquals(5, y.getInt("tax"));
        assertEquals(40, y.getInt("limits.groups.hype"));
        assertEquals("[BEDROCK, name:сфера]", y.getStringList("forbidden").toString());
        assertEquals(5, y.getInt("something-new"));
        assertTrue(lost.toString(), lost.isEmpty() && y.getInt("limits.groups.king") == 99 || lost.toString().contains("king"));
    }
}
