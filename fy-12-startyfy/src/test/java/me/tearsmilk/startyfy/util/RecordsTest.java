package me.tearsmilk.startyfy.util;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RecordsTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private File file;

    @Before
    public void file() {
        file = new File(folder.getRoot(), "data/homes.txt");
    }

    private Records open() throws IOException {
        return new Records(file, key -> fail("cannot read " + key));
    }

    private static void set(Records r, UUID id, String word, String value) throws IOException {
        r.of(id).put(word, new String[] {value});
        r.write(id, word);
    }

    private static String show(Records r, UUID id) {
        Map<String, String> out = new TreeMap<>();
        r.look(id).forEach((k, v) -> out.put(k, String.join(",", v)));
        return out.toString();
    }

    /** In memory and on the disk. */
    private void has(Records r, UUID id, String all) throws IOException {
        assertEquals(all, show(r, id));
        assertEquals("on the disk", all, show(open(), id));
    }

    private Records full() throws IOException {
        file.delete();
        Records r = open();
        set(r, A, "home", "1");
        set(r, A, "mine", "2");
        set(r, A, "база", "3");
        set(r, B, "home", "old");
        set(r, B, "other", "old");
        set(r, C, "home", "c");
        return r;
    }

    @Test
    public void moved() throws IOException {
        Records r = full();
        r.move(A, B);
        has(r, B, "{home=1, mine=2, база=3}");
        has(r, A, "{}");
        has(r, C, "{home=c}");
        r.move(A, B); // again: nothing changes
        has(r, B, "{home=1, mine=2, база=3}");
        r.move(B, A);
        has(r, A, "{home=1, mine=2, база=3}");
        has(r, B, "{}");
    }

    @Test
    public void nothingToMove() throws IOException {
        Records r = open();
        set(r, B, "home", "b");
        r.move(A, B);
        has(r, B, "{home=b}");
    }

    @Test
    public void interruptedAnywhere() throws IOException {
        int steps = 0;
        for (int n = 1; ; n++) {
            Records r = full();
            int[] left = {n};
            r.step = () -> {
                if (--left[0] == 0) {
                    throw new IllegalStateException("crash");
                }
            };
            try {
                r.move(A, B);
                break;
            } catch (IllegalStateException e) {
                steps++;
            }
            Records after = open();
            after.move(A, B);
            has(after, B, "{home=1, mine=2, база=3}");
            has(after, A, "{}");
            has(after, C, "{home=c}");
            r.step = () -> { };
            r.move(A, B); // or the server runs on after an error of the disk
            has(r, B, "{home=1, mine=2, база=3}");
            has(r, A, "{}");
        }
        assertTrue("steps " + steps, steps >= 9);
    }

    /** A write that was waiting while the player moved must not bring the old record back. */
    @Test
    public void lateWrite() throws IOException {
        Records r = full();
        r.of(A).put("last", new String[] {"9"});
        r.move(A, B);
        r.write(A, "last");
        r.write(A, "home");
        has(r, A, "{}");
        has(r, B, "{home=1, last=9, mine=2, база=3}");
    }

    @Test
    public void oneRecordEach() throws IOException {
        for (int crash = 0; crash < 3; crash++) {
            file.delete();
            Records r = open();
            set(r, A, "", "a");
            set(r, B, "", "b");
            int[] left = {crash};
            r.step = () -> {
                if (--left[0] == 0) {
                    throw new IllegalStateException("crash");
                }
            };
            try {
                r.move(A, B, (mine, his) -> mine[0].compareTo(his[0]) > 0 ? mine : his);
            } catch (IllegalStateException e) {
                r = open();
                r.move(A, B, (mine, his) -> mine[0].compareTo(his[0]) > 0 ? mine : his);
            }
            has(r, A, "{}");
            has(r, B, "{=b}");
        }
    }
}
