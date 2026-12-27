package me.tearsmilk.buyerfy.core;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DailyTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final ZoneId UTC = ZoneOffset.UTC;
    /** 2026-12-27 12:00 UTC */
    private static final long NOON = LocalDate.of(2026, 12, 27).atStartOfDay(UTC).plusHours(12).toInstant().toEpochMilli();
    private static final long DAY = 86_400_000L;

    private final List<String> warnings = new ArrayList<>();

    private Daily open(boolean minus) throws Exception {
        Daily d = new Daily(new File(dir.getRoot(), "daily.log"), warnings::add);
        Daily.Rules r = new Daily.Rules();
        r.zone = UTC;
        r.resetHour = 3;
        r.max = 14;
        r.minus = minus;
        r.tasks.add(new Daily.Task("fishing", "fish", 1000, Arrays.asList("COD", "salmon")));
        r.tasks.add(new Daily.Task("ores", "ores", 500, Arrays.asList("COAL")));
        r.rewards.add(new Daily.Reward(1, "money", 100, 0, null, null));
        r.rewards.add(new Daily.Reward(3, "diamonds", 0, 0, "DIAMOND 8", null));
        d.rules(r);
        return d;
    }

    @Test
    public void theDayBeginsAtTheResetHourAndTasksTakeTurns() throws Exception {
        Daily d = open(false);
        assertEquals("2026-12-27", d.day(NOON));
        assertEquals("before 03:00 it is still yesterday", "2026-12-26", d.day(NOON - 10 * 3_600_000L));
        assertEquals(15 * 3_600_000L, d.left(NOON));
        String today = d.day(NOON);
        String tomorrow = d.day(NOON + DAY);
        assertFalse(d.task(today).id.equals(d.task(tomorrow).id));
        assertEquals(d.task(today).id, d.task(d.day(NOON + 2 * DAY)).id);
        assertTrue(new Daily.Task("x", "", 1, Arrays.asList("cod")).counts("COD", "anything"));
        assertTrue(new Daily.Task("x", "", 1, Arrays.asList("FISH_KEY")).counts("PAPER", "fish_key"));
    }

    @Test
    public void progressThenOneRewardPerDay() throws Exception {
        Daily d = open(false);
        String day = d.day(NOON);
        double need = d.task(day).sum;
        assertNull(d.earned(A, need / 2, NOON, new Random(1)));
        assertEquals(need / 2, d.state(A, day).progress, 1e-9);
        Daily.Done done = d.earned(A, need, NOON, new Random(1));
        assertNotNull(done);
        assertEquals(1, done.streak);
        assertTrue(done.reward == 0 || done.reward == 1);
        assertNull("only once a day", d.earned(A, need * 5, NOON + 1000, new Random(1)));
        assertTrue(d.done(A, day));
        assertEquals("the next day begins with nothing", 0, d.state(A, d.day(NOON + DAY)).progress, 1e-9);
        assertNull(d.earned(B, 0, NOON, new Random(1)));
    }

    @Test
    public void streakGrowsResetsOrShrinks() throws Exception {
        assertEquals(1, Daily.next(0, "", "2026-12-27", 14, false));
        assertEquals(5, Daily.next(4, "2026-12-26", "2026-12-27", 14, false));
        assertEquals("at most max", 14, Daily.next(14, "2026-12-26", "2026-12-27", 14, false));
        assertEquals("a missed day: again from the start", 1, Daily.next(9, "2026-12-24", "2026-12-27", 14, false));
        assertEquals("minus: one less per missed day (two missed)", 8, Daily.next(9, "2026-12-24", "2026-12-27", 14, true));
        assertEquals(9, Daily.shown(9, "2026-12-26", "2026-12-27", 14, false));
        assertEquals(0, Daily.shown(9, "2026-12-25", "2026-12-27", 14, false));
        assertEquals(8, Daily.shown(9, "2026-12-25", "2026-12-27", 14, true));
        assertEquals(0, Daily.shown(0, "", "2026-12-27", 14, true));
        Daily d = open(false);
        for (int i = 0; i < 3; i++) {
            long t = NOON + i * DAY;
            assertNotNull(d.earned(A, 100_000, t, new Random(i)));
        }
        assertEquals(3, d.streak(A, d.day(NOON + 2 * DAY)));
        assertEquals("a day without the deal: shown as 0 after it", 0, d.streak(A, d.day(NOON + 4 * DAY)));
    }

    @Test
    public void aKilledServerKeepsProgressAndNeverGivesTwice() throws Exception {
        Daily d = open(false);
        String day = d.day(NOON);
        d.earned(A, 300, NOON, new Random(1));
        Daily.Done done = d.earned(A, 100_000, NOON, new Random(1));
        assertNotNull(done);
        // no paid(), no close(): the server died while the reward was handed out
        Daily again = open(false);
        assertTrue(again.done(A, day));
        assertEquals(1, again.streak(A, day));
        assertNull("not finished a second time", again.earned(A, 100_000, NOON + 5000, new Random(1)));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains(A.toString()) && warnings.get(0).contains("not given again"));
        again.paid(A, day);
        again.close();
        warnings.clear();
        open(false);
        assertTrue("paid: no warning any more", warnings.isEmpty());
    }

    @Test
    public void aTornLineHasNotHappened() throws Exception {
        Daily d = open(false);
        String day = d.day(NOON);
        d.earned(A, 200, NOON, new Random(1));
        d.close();
        try (FileOutputStream o = new FileOutputStream(new File(dir.getRoot(), "daily.log"), true)) {
            o.write(("S\t" + A + "\t" + day + "\t999").getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(200, open(false).state(A, day).progress, 1e-9);
    }

    @Test
    public void aMoveTakesEverything() throws Exception {
        Daily d = open(false);
        String day = d.day(NOON);
        d.earned(A, 100_000, NOON, new Random(1));
        assertTrue(d.move(A, B));
        assertFalse(d.move(A, B));
        Daily again = open(false);
        assertTrue(again.done(B, day));
        assertFalse(again.done(A, day));
    }

    @Test
    public void rewardsByWeight() {
        List<Daily.Reward> all = Arrays.asList(new Daily.Reward(1, "a", 0, 0, null, null), new Daily.Reward(0, "never", 0, 0, null, null), new Daily.Reward(3, "c", 0, 0, null, null));
        int[] n = new int[3];
        Random r = new Random(7);
        for (int i = 0; i < 4000; i++) {
            n[Daily.pick(all, r)]++;
        }
        assertEquals(0, n[1]);
        assertTrue(n[2] > n[0] * 2);
        assertEquals(-1, Daily.pick(new ArrayList<>(), r));
    }
}
