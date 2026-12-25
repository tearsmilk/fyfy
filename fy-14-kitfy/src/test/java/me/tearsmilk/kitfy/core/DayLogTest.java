package me.tearsmilk.kitfy.core;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class DayLogTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final long noon = LocalDate.parse("2026-12-24").atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    private static final long DAY = 24 * 3600_000L;

    private static List<String> replay(DayLog log, String from) throws Exception {
        List<String> out = new ArrayList<>();
        log.replay(from, f -> out.add(String.join("|", f)));
        return out;
    }

    /** A sale over midnight has its two lines in two files. */
    @Test
    public void overMidnight() throws Exception {
        DayLog log = new DayLog(dir.getRoot());
        log.append(DayLog.line("S", 1), noon);
        String at = log.position(noon);
        log.append(DayLog.line("S", 2), noon);
        log.append(DayLog.line("D", 2), noon + DAY);
        log.close();
        assertEquals(2, log.files().size());
        assertEquals(Arrays.asList("S|2", "D|2"), replay(new DayLog(dir.getRoot()), at));
        assertEquals(3, replay(new DayLog(dir.getRoot()), "").size());
    }

    @Test
    public void aTornLineDoesNotSpoilTheNext() throws Exception {
        DayLog log = new DayLog(dir.getRoot());
        log.append(DayLog.line("S", "Имя"), noon);
        log.close();
        File f = log.files().get(0);
        Files.write(f.toPath(), "S\thalf a li".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        DayLog next = new DayLog(dir.getRoot());
        next.append(DayLog.line("S", 3), noon);
        assertEquals(Arrays.asList("S|Имя", "S|3"), replay(next, ""));
    }

    @Test
    public void aClockSetBackStaysInTheNewestFile() throws Exception {
        DayLog log = new DayLog(dir.getRoot());
        log.append("a", noon);
        String at = log.position(noon);
        log.append("b", noon - DAY);
        log.close();
        DayLog next = new DayLog(dir.getRoot());
        next.append("c", noon - DAY);
        assertEquals(1, next.files().size());
        assertEquals(Arrays.asList("b", "c"), replay(next, at));
    }

    @Test
    public void oldDaysGoButNotWhatIsNeeded() throws Exception {
        DayLog log = new DayLog(dir.getRoot());
        for (int i = 10; i >= 0; i--) {
            log.append("x", noon - i * DAY);
        }
        log.forget(3, noon, "2026-12-18.log:0");
        assertEquals("2026-12-18.log", log.files().get(0).getName());
        log.forget(3, noon, log.position(noon));
        assertEquals(4, log.files().size());
    }
}
