package me.tearsmilk.rainfy.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class YamlFilesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void damagedFileIsKept() throws Exception {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setLevel(Level.OFF);
        File file = folder.newFile("queue.yml");
        File copy = new File(file.getPath() + ".broken");
        byte[] good = "queue: [{rain: coins}]\n".getBytes();
        Files.write(file.toPath(), good);
        assertEquals(1, YamlFiles.load(file, quiet).getMapList("queue").size());
        assertFalse(copy.exists());
        byte[] bad = "queue: [{rain: coins}\n  price: ::".getBytes();
        Files.write(file.toPath(), bad);
        assertTrue(YamlFiles.load(file, quiet).getMapList("queue").isEmpty());
        assertArrayEquals(bad, Files.readAllBytes(copy.toPath()));
        assertTrue(YamlFiles.load(new File(folder.getRoot(), "none.yml"), quiet).getKeys(false).isEmpty());
    }
}
