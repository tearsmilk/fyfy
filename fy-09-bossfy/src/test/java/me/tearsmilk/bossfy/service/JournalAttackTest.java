package me.tearsmilk.bossfy.service;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class JournalAttackTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private void torn(String tail) throws Exception {
        File f = new File(dir.getRoot(), "rewards.log");
        Files.write(f.toPath(), tail.getBytes(StandardCharsets.UTF_8));
        Journal j = new Journal(f);
        assertEquals(Collections.emptyList(), j.read());
        j.append(Arrays.asList("+\tB", "+\tC"));
        assertEquals(Arrays.asList("+\tB", "+\tC"), new Journal(f).read());
    }

    @Test
    public void aLineCutInHalfDoesNotSpoilTheNextWrite() throws Exception {
        torn("+\tA\tha");
    }

    @Test
    public void linesOfAnUnfinishedWriteStayUnread() throws Exception {
        torn("+\tA\n");
    }

    /** An admin deletes the file while the server runs. */
    @Test
    public void aDeletedFileBeginsAgain() throws Exception {
        File f = new File(dir.getRoot(), "rewards.log");
        Journal j = new Journal(f);
        j.append(Collections.singletonList("+\tA"));
        Files.delete(f.toPath());
        j.append(Collections.singletonList("+\tB"));
        assertEquals(Collections.singletonList("+\tB"), new Journal(f).read());
    }
}
