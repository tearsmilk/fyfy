package me.tearsmilk.relogfy.leave;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PendingTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final UUID a = UUID.randomUUID();

    private Pending open() {
        Logger log = Logger.getAnonymousLogger();
        log.setLevel(Level.OFF);
        return new Pending(folder.getRoot(), log);
    }

    @Test
    public void markIsOnTheDiskAtOnce() {
        assertTrue(open().put(a, Pending.Kind.LOST_ITEMS));
        Pending pending = open();
        assertEquals(Pending.Kind.LOST_ITEMS, pending.get(a));
        pending.remove(a);
        assertNull(open().get(a));
    }

    @Test
    public void damagedFileIsKept() throws IOException {
        byte[] bad = "players: {x: [".getBytes(StandardCharsets.UTF_8);
        Files.write(new File(folder.getRoot(), "pending.yml").toPath(), bad);
        assertTrue(open().put(a, Pending.Kind.KILL));
        assertArrayEquals(bad, Files.readAllBytes(new File(folder.getRoot(), "pending.yml.broken").toPath()));
        assertEquals(Pending.Kind.KILL, open().get(a));
    }

    @Test
    public void thePenaltyFollowsToANewId() throws Exception {
        java.io.File folder = java.nio.file.Files.createTempDirectory("pending").toFile();
        java.util.UUID old = new java.util.UUID(1, 1);
        java.util.UUID now = new java.util.UUID(2, 2);
        Pending p = new Pending(folder, java.util.logging.Logger.getAnonymousLogger());
        org.junit.Assert.assertTrue(p.put(old, Pending.Kind.KILL));
        org.junit.Assert.assertTrue(p.move(old, now));
        org.junit.Assert.assertFalse(p.move(old, now));
        p = new Pending(folder, java.util.logging.Logger.getAnonymousLogger());
        org.junit.Assert.assertEquals(Pending.Kind.KILL, p.get(now));
        org.junit.Assert.assertNull(p.get(old));
    }
}
