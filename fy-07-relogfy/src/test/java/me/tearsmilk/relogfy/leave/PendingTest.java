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
}
