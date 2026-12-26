package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** mines/spawn.yml on a real disk: menus write it, the owner edits it. */
public class OwnerFilesTest {

    private static final String GOOD = "name: Шахта\nreset-seconds: 600\n";

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> log = new ArrayList<>();
    private OwnerFiles files;
    private File folder;
    private File mine;

    @Before
    public void start() throws Exception {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.add(r.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        files = new OwnerFiles(logger);
        folder = dir.newFolder("mines");
        mine = new File(folder, "spawn.yml");
        write(GOOD);
    }

    private void write(String text) throws Exception {
        Files.write(mine.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static YamlConfiguration yaml(int seconds) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", "Шахта");
        y.set("reset-seconds", seconds);
        return y;
    }

    private File[] copies(String word) {
        return folder.listFiles((d, n) -> n.startsWith("spawn.yml." + word + "-") && !n.endsWith(".yml"));
    }

    private void saved(int seconds) throws Exception {
        assertEquals(seconds, SafeFile.parse(SafeFile.read(mine)).getInt("reset-seconds"));
    }

    @Test
    public void savesFromTheMenuNeedNoCopy() throws Exception {
        assertEquals("Шахта", files.load(mine).getString("name"));
        files.save(mine, yaml(60));
        files.save(mine, yaml(70));
        saved(70);
        assertEquals(1, folder.list().length);
        assertTrue(log.toString(), log.isEmpty());
    }

    @Test
    public void anEditByHandIsKept() throws Exception {
        files.load(mine);
        String edit = "# моё\nname: Другая\nreset-seconds: 5\n";
        write(edit);
        files.save(mine, yaml(60));
        saved(60);
        File[] copies = copies("edited");
        assertEquals(1, copies.length);
        assertArrayEquals(edit.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(copies[0].toPath()));
        assertTrue(log.toString(), log.get(0).contains("mines/spawn.yml") && log.get(0).contains(copies[0].getName()));
        files.save(mine, yaml(61));
        assertEquals("one copy is enough", 1, copies("edited").length);
    }

    @Test
    public void aFileWithAMistakeIsKept() throws Exception {
        String bad = GOOD + "  : : bad [\n";
        files.load(mine);
        write(bad);
        assertNull(files.load(mine));
        assertTrue(log.toString(), log.get(0).contains("mines/spawn.yml has an error"));
        assertEquals("the last good content", 600, files.current(mine).getInt("reset-seconds"));
        files.save(mine, yaml(60));
        saved(60);
        assertEquals(1, copies("broken").length);
        assertArrayEquals(bad.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(copies("broken")[0].toPath()));
    }

    @Test
    public void aBrokenFileThatWasNeverReadIsKept() throws Exception {
        write("a: [\n");
        assertNull(files.load(mine));
        files.save(mine, yaml(60));
        assertEquals(1, copies("broken").length);
    }

    @Test
    public void otherLettersAreNotLost() throws Exception {
        byte[] windows = GOOD.getBytes(Charset.forName("windows-1251"));
        Files.write(mine.toPath(), windows);
        assertNull(files.load(mine));
        assertTrue(log.toString(), log.get(0).contains("UTF-8"));
        assertArrayEquals(windows, Files.readAllBytes(mine.toPath()));
        files.save(mine, yaml(60));
        assertArrayEquals(windows, Files.readAllBytes(copies("broken")[0].toPath()));
    }

    @Test
    public void aFileWithABadValueIsKept() throws Exception {
        assertNotNull(files.load(mine));
        files.keepCopy(mine);
        files.save(mine, yaml(60));
        assertEquals(1, copies("edited").length);
    }

    @Test
    public void nothingIsWrittenWithoutTheCopy() throws Exception {
        files.load(mine);
        assertTrue(mine.delete() && mine.mkdir()); // cannot be read
        files.save(mine, yaml(60));
        assertTrue(mine.isDirectory());
        assertTrue(log.toString(), log.get(0).contains("Could not save mines/spawn.yml"));
    }
}
