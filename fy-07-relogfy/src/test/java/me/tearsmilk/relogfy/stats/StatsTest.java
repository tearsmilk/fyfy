package me.tearsmilk.relogfy.stats;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StatsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();

    private Stats open() {
        Logger log = Logger.getAnonymousLogger();
        log.setLevel(Level.OFF);
        return new Stats(folder.getRoot(), log);
    }

    @Test
    public void survivesARestart() {
        Stats stats = open();
        stats.addKill(a, "Ann");
        stats.addKill(a, "Ann");
        stats.addKill(b, "Bob");
        stats.addLog(b, "Bob");
        stats.acceptPvp(b, "Bob");
        stats.save();
        stats = open();
        assertEquals(2, stats.get(a, Stats.Kind.KILLS));
        assertEquals(1, stats.get(b, Stats.Kind.LOGS));
        assertTrue(stats.pvpAccepted(b));
        assertFalse(stats.pvpAccepted(a));
        List<Stats.Row> top = stats.top(Stats.Kind.KILLS, 1);
        assertEquals(1, top.size());
        assertEquals("Ann", top.get(0).name);
        assertEquals(0, stats.top(Stats.Kind.DEATHS, 10).size());
        assertEquals(0, stats.top(Stats.Kind.KILLS, 0).size());
    }

    @Test
    public void damagedFileIsKept() throws IOException {
        File file = new File(folder.getRoot(), "stats.yml");
        byte[] bad = "players:\n  x: {name: [".getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), bad);
        Stats stats = open();
        stats.addKill(a, "Ann");
        stats.save();
        assertArrayEquals(bad, Files.readAllBytes(new File(folder.getRoot(), "stats.yml.broken").toPath()));
        assertEquals(1, open().get(a, Stats.Kind.KILLS));
    }

    @Test
    public void theNumbersFollowToANewIdOnce() throws Exception {
        java.io.File folder = java.nio.file.Files.createTempDirectory("stats").toFile();
        java.util.UUID old = new java.util.UUID(1, 1);
        java.util.UUID now = new java.util.UUID(2, 2);
        Stats s = new Stats(folder, java.util.logging.Logger.getAnonymousLogger());
        s.addKill(old, "Ann");
        s.addKill(old, "Ann");
        s.acceptPvp(old, "Ann");
        s.addKill(now, "Ann");
        s.addDeath(now, "Ann");
        org.junit.Assert.assertTrue(s.move(old, now));
        org.junit.Assert.assertFalse(s.move(old, now));
        s = new Stats(folder, java.util.logging.Logger.getAnonymousLogger());
        org.junit.Assert.assertEquals(3, s.get(now, Stats.Kind.KILLS));
        org.junit.Assert.assertEquals(1, s.get(now, Stats.Kind.DEATHS));
        org.junit.Assert.assertTrue(s.pvpAccepted(now));
        org.junit.Assert.assertEquals(0, s.get(old, Stats.Kind.KILLS));
        org.junit.Assert.assertTrue("and back", s.move(now, old));
        org.junit.Assert.assertEquals(3, s.get(old, Stats.Kind.KILLS));
    }
}
