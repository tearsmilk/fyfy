package me.tearsmilk.trophyfy.stats;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;

public class StatsManagerTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    @Test
    public void anEntryWithAWrongIdStaysInTheFile() throws Exception {
        UUID id = UUID.randomUUID();
        File f = new File(dir.getRoot(), "stats.yml");
        Files.write(f.toPath(), ("players:\n  Steve:\n    name: Steve\n    earned: 7.5\n    steals: 3\n  " + id + ":\n    name: Ann\n    earned: 2.0\n")
                .getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 2; i++) { // also over a second start
            StatsManager stats = new StatsManager(dir.getRoot(), Logger.getAnonymousLogger());
            assertEquals(1, stats.top(StatsManager.Category.EARNED, 9).size());
            stats.save();
            YamlConfiguration now = YamlConfiguration.loadConfiguration(f);
            assertEquals(7.5, now.getDouble("players.Steve.earned"), 0);
            assertEquals(3, now.getInt("players.Steve.steals"));
            assertEquals(2, now.getDouble("players." + id + ".earned"), 0);
        }
    }

    @Test
    public void theNumbersFollowToANewIdOnce() throws Exception {
        UUID old = UUID.randomUUID();
        UUID now = UUID.randomUUID();
        byte[] before = ("players:\n  " + old + ":\n    name: Ann\n    earned: 7.5\n    steals: 3\n  " + now + ":\n    name: Ann\n    earned: 2.0\n    steals: 1\n")
                .getBytes(StandardCharsets.UTF_8);
        File f = new File(dir.getRoot(), "stats.yml");
        for (int i = 0; i < 2; i++) { // the second time as if the server had died before the write
            Files.write(f.toPath(), before);
            StatsManager stats = new StatsManager(dir.getRoot(), Logger.getAnonymousLogger());
            assertEquals(true, stats.move(old, now));
            assertEquals(false, stats.move(old, now));
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
            assertEquals(9.5, yaml.getDouble("players." + now + ".earned"), 0);
            assertEquals(4, yaml.getInt("players." + now + ".steals"));
            assertEquals(1, stats.top(StatsManager.Category.EARNED, 9).size());
            assertEquals(false, yaml.contains("players." + old));
        }
    }
}
