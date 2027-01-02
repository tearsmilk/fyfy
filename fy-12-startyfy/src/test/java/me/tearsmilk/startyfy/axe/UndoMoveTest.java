package me.tearsmilk.startyfy.axe;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class UndoMoveTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private File folder;
    private UndoStore store;

    @Before
    public void open() {
        folder = new File(tmp.getRoot(), "undo");
        store = new UndoStore(folder);
    }

    private static File text(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static String read(File f) throws IOException {
        assertNotNull(f);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private void act(UUID id, String text) throws IOException {
        store.done(id, text(store.fresh(id, "undo"), text));
    }

    private void check(UndoStore s) throws IOException {
        assertEquals(1, s.count(B, false));
        assertEquals("one", read(s.top(B, false)));
        assertEquals(1, s.count(B, true));
        assertEquals("back of two", read(s.top(B, true)));
        assertEquals(0, new UndoStore(folder).count(A, false));
        assertFalse(new File(folder, A.toString()).exists());
    }

    private void fill() throws IOException {
        act(A, "one");
        act(A, "two");
        store.used(A, store.top(A, false), false, text(store.fresh(A, "part"), "back of two"));
    }

    @Test
    public void moved() throws IOException {
        fill();
        act(B, "of the other");
        act(B, "of the other 2");
        store.move(A, B);
        check(store);
        check(new UndoStore(folder)); // the disk says the same
        store.move(A, B);
        check(store);
        act(B, "three");
        assertEquals("three", read(store.top(B, false)));
        store.move(B, A);
        assertEquals("three", read(store.top(A, false)));
        assertEquals(0, new UndoStore(folder).count(B, false));
    }

    @Test
    public void nothingToMove() throws IOException {
        act(B, "kept");
        store.move(A, B);
        assertEquals("kept", read(store.top(B, false)));
        assertTrue(new File(folder, A.toString()).mkdirs()); // an empty folder is nothing too
        store.move(A, B);
        store.move(B, B);
        assertEquals("kept", read(store.top(B, false)));
        new UndoStore(new File(tmp.getRoot(), "never")).move(A, B);
    }

    /** The files of the other are half gone, the folder has its old name: the next try finishes it. */
    @Test
    public void crashBetween() throws IOException {
        fill();
        act(B, "of the other");
        act(B, "of the other 2");
        File first = new File(folder, B + "/1.undo");
        assertTrue(first.delete());
        UndoStore next = new UndoStore(folder);
        next.move(A, B);
        check(next);
        new UndoStore(folder).move(A, B);
        check(new UndoStore(folder));
    }

    /** A big action goes on after he has left and got his new UUID. */
    @Test
    public void duringAnAction() throws IOException {
        act(A, "one");
        File open = text(store.fresh(A, "undo"), "big");
        File late = store.fresh(A, "undo"); // its first piece comes after the move
        store.move(A, B);
        store.done(A, open);
        assertEquals("big", read(store.top(B, false)));
        store.done(A, text(late, "late"));
        assertEquals("late", read(store.top(B, false)));
        assertEquals("late", read(new UndoStore(folder).top(B, false)));
        assertEquals(3, store.count(B, false));
        // an undo of his that was running: used up under the new name
        File top = store.top(A, false);
        store.used(A, top, false, null);
        assertEquals("big", read(store.top(B, false)));
        store.move(B, A);
        assertEquals("big", read(store.top(A, false)));
        assertNull("asked by the disk: in this run the old UUID still leads to the new one", new UndoStore(folder).top(B, false));
    }
}
