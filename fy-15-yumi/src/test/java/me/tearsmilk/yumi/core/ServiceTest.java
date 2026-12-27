package me.tearsmilk.yumi.core;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Giving, times, and the file with everything in it. */
public class ServiceTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final long DAY = 86_400_000L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private File file;
    private Book book;
    private Service s;
    private long now = 1_800_000_000_000L;
    private final List<String> events = new ArrayList<>();
    private int guarded;

    @Before
    public void start() throws IOException {
        file = new File(tmp.getRoot(), "data/players.txt");
        open();
    }

    private void open() throws IOException {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        book = new Book(file, quiet);
        s = new Service(book, () -> now, RightsTest.NONE, t -> t, new Service.Listener() {
            @Override
            public void changed(UUID player, Rights before, Rights after) {
                events.add(before.primary.id + ">" + after.primary.id);
            }

            @Override
            public void guarded(UUID player, String name, String by, String what) {
                guarded++;
            }

            @Override
            public void failed(IOException error) {
                events.add("failed");
            }
        });
        s.groups(RightsTest.ALL, true);
    }

    private void again() throws IOException {
        book.close();
        open();
    }

    @Test
    public void giveTakeSet() throws IOException {
        s.here(A, true);
        assertTrue(s.give(A, "Ann", "LOW", 0, "x"));
        assertTrue(s.give(A, "Ann", "mid", 86400, "x"));
        assertEquals("mid", s.primaryGroup(A));
        assertEquals("[mid, low]", s.groups(A).keySet().toString());
        assertEquals(now + DAY, (long) s.groups(A).get("mid"));
        assertFalse(s.give(A, "Ann", "nothing", 0, "x"));
        assertFalse("everybody has it", s.give(A, "Ann", "default", 0, "x"));
        assertFalse(s.take(A, "high", "x"));
        assertTrue(s.set(A, "Ann", "alone", 0, "x"));
        assertEquals("[alone]", s.groups(A).keySet().toString());
        again();
        assertEquals("{alone=0}", s.groups(A).toString());
        assertEquals(A, s.find("aNN"));
        assertTrue(s.set(A, null, "default", 0, "x"));
        assertEquals("{}", s.groups(A).toString());
        assertEquals("[default>low, low>mid, mid>alone, alone>default]", events.toString());
    }

    @Test
    public void timeIsAdded() {
        s.give(A, "Ann", "low", 86400, "x");
        s.give(A, "Ann", "low", 86400, "x");
        assertEquals(now + 2 * DAY, (long) s.groups(A).get("low"));
        now += 3 * DAY;
        s.give(A, "Ann", "low", 86400, "x");
        assertEquals("the old one had ended", now + DAY, (long) s.groups(A).get("low"));
        s.groups(RightsTest.ALL, false);
        now += 1000;
        s.give(A, "Ann", "low", 86400, "x");
        assertEquals("replace", now + DAY, (long) s.groups(A).get("low"));
        s.give(A, "Ann", "low", 0, "x");
        s.give(A, "Ann", "low", 86400, "x");
        assertEquals("what is for ever stays so", 0, (long) s.groups(A).get("low"));
    }

    @Test
    public void itEndsToTheMillisecond() throws IOException {
        s.here(A, true);
        s.give(A, "Ann", "low", 0, "x");
        s.give(A, "Ann", "mid", 60, "x");
        s.node(null, B, "Bob", "some.node", true, Span.seconds(30), "x");
        events.clear();
        List<String> ended = new ArrayList<>();
        Service.Ended told = (id, name, groups, nodes) -> ended.add(name + groups + nodes);
        now += 59_999;
        assertEquals("mid", s.primaryGroup(A));
        now += 1;
        assertEquals("without any timer", "low", s.primaryGroup(A));
        assertNull(s.permission(B, "some.node"));
        s.tick(told);
        s.tick(told);
        ended.sort(null);
        assertEquals("[Ann[mid][], Bob[][some.node]]", ended.toString());
        events.sort(null);
        assertEquals("[default>default, mid>low]", events.toString());
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("ended mid"));
        again();
        assertEquals("{low=0}", s.groups(A).toString());

        s.give(A, "Ann", "mid", 60, "x");
        book.close();
        now += DAY; // the server was off
        open();
        ended.clear();
        s.tick(told);
        assertEquals("[Ann[mid][]]", ended.toString());
    }

    @Test
    public void aFileWithDamage() throws IOException {
        s.give(A, "Ann", "low", 0, "x");
        s.node(null, A, "Ann", "a.*", false, Span.FOREVER, "x\ty\n");
        s.give(B, "Bob", "mid", 0, "x");
        book.close();
        String good = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        String half = System.currentTimeMillis() + "\tx\ttake low\t" + A + "\tAnn\t\t";
        write(good + half);
        open();
        assertEquals("the half line has not happened", "{low=0}", s.groups(A).toString());
        assertFalse(s.permission(A, "a.b"));
        assertEquals(good, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        book.close();
        write(good + "nonsense\n" + good.split("\n")[0].replace("low@0", "low@x") + "\n");
        open();
        assertEquals("{low=0}", s.groups(A).toString());
        assertEquals("{mid=0}", s.groups(B).toString());
        assertTrue(new File(file.getPath() + ".broken").exists());
        book.close();
        write(good.substring(0, good.length() - 1)); // only the line break is missing
        open();
        assertEquals("{mid=0}", s.groups(B).toString());
        s.take(B, "mid", "x");
        again();
        assertEquals("{}", s.groups(B).toString());
        assertEquals("{low=0}", s.groups(A).toString());
    }

    private void write(String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void nothingIsHalfDone() throws IOException {
        s.give(A, "Ann", "low", 0, "x");
        book.close(); // the disk is gone
        events.clear();
        assertFalse(s.give(A, "Ann", "mid", 0, "x"));
        assertEquals("low", s.primaryGroup(A));
        assertEquals("[failed]", events.toString());
    }

    @Test
    public void aNewId() throws IOException {
        s.give(A, "Ann", "low", 86400, "x");
        s.node(null, A, "Ann", "one", true, Span.FOREVER, "x");
        s.give(B, "Ann", "low", 0, "x");
        assertTrue(s.move(A, B));
        assertFalse(s.move(A, B));
        again();
        assertEquals("{low=0}", s.groups(B).toString());
        assertTrue(s.permission(B, "one"));
        assertEquals("{}", s.groups(A).toString());
        assertNull(s.permission(A, "one"));
        assertEquals(B, s.find("Ann"));
    }

    @Test
    public void rulesAndTheLog() {
        Guard.Actor op = GuardTest.actor(Person.NOBODY, true);
        Service.Result r = s.node(op, A, "Ann", "*", true, Span.FOREVER, "Op");
        assertEquals(Service.No.FORBIDDEN, r.no);
        assertNull(s.permission(A, "x"));
        assertEquals(0, guarded);
        assertTrue(s.node(null, A, "Ann", "*", true, Span.FOREVER, "CONSOLE").ok());
        assertTrue(s.permission(A, "x"));
        assertEquals(1, guarded);
        assertTrue(s.give(B, "Bob", "high", 0, "x"));
        assertEquals("a group with a star in it", 2, guarded);
        assertTrue(s.give(B, "Bob", "low", 0, "x"));
        assertEquals(2, guarded);
    }

    @Test
    public void aLongFileBecomesShort() throws IOException {
        s.give(B, "Bob", "mid", 0, "x");
        for (int i = 0; i < 10_001; i++) {
            s.give(A, "Ann", "low", 0, "x");
            s.take(A, "low", "x");
        }
        s.give(A, "Ann", "low", 0, "x");
        again();
        assertEquals(2, Files.readAllLines(file.toPath()).size());
        assertEquals("{low=0}", s.groups(A).toString());
        assertEquals("{mid=0}", s.groups(B).toString());
        assertEquals(1, new File(file.getParentFile(), "old").list().length);
    }
}
