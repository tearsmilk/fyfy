package me.tearsmilk.startyfy.chat;

import me.tearsmilk.startyfy.util.Records;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class MuteMoveTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aMuteGivenWhileHeIsMovedCounts() throws Exception {
        UUID old = new UUID(1, 1);
        UUID now = new UUID(2, 2);
        UUID[] before = {null};
        Mutes m = new Mutes(new Records(folder.newFile(), k -> { }), id -> id.equals(now) ? before[0] : null, Runnable::run, e -> { throw new AssertionError(e); });
        long t = System.currentTimeMillis();
        m.put(old, new Mutes.Mute(t + 3600_000, "a", "spam"));
        m.move(old, now);
        m.put(old, new Mutes.Mute(t + 7200_000, "a", "later")); // the name still leads to the old one
        before[0] = old;
        assertEquals("later", m.of(now).why);
        m.put(now, new Mutes.Mute(t + 60_000, "a", "mercy"));
        assertEquals("mercy", m.of(now).why);
        m.put(old, new Mutes.Mute(t + 30_000, "a", "short"));
        assertEquals("mercy", m.of(now).why);
        assertTrue(m.remove(now));
        assertNull(m.of(now));
    }

    @Test
    public void theLongerMuteStays() {
        String[] hour = {"3600000", "admin", "ad"};
        String[] forever = {String.valueOf(Long.MAX_VALUE), "admin", ""};
        assertSame(forever, Mutes.longer(hour, forever));
        assertSame(forever, Mutes.longer(forever, hour));
        assertSame(hour, Mutes.longer(new String[] {"?"}, hour));
        assertSame(hour, Mutes.longer(hour, new String[] {"?"}));
    }
}
