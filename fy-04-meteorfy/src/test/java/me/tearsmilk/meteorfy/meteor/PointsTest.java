package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Location;
import org.bukkit.World;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** points.yml is written by the plugin and edited by hand. */
public class PointsTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> log = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();

    @Before
    public void quiet() {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.add(r.getMessage());
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        });
    }

    private File write(String name, String text, String charset) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.write(f.toPath(), text.getBytes(charset));
        return f;
    }

    private String text(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private File[] copies() {
        return dir.getRoot().listFiles((d, n) -> n.contains("broken"));
    }

    private Points points() {
        Points p = new Points(dir.getRoot(), logger);
        p.load();
        return p;
    }

    private static Location at(String world, int x) {
        return new Location((World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[] {World.class}, (p, m, a) -> world), x, 64, 0);
    }

    @Test
    public void aWorldWithSpacesInItsNameIsReadAgain() {
        points().add(at("my old world", 7));
        assertEquals("[my old world 7 64 0]", points().list().toString());
        assertEquals("[]", log.toString());
    }

    @Test
    public void whatIsNoPointStaysAndIsNamed() throws Exception {
        File f = write("points.yml", "points:\n- world 1 2 3\n- my world 4 5 6\n- world 7,8,9\n- {x: 1}\n", "UTF-8");
        Points p = points();
        assertEquals("[world 1 2 3, my world 4 5 6]", p.list().toString());
        assertTrue(log.toString(), log.toString().contains("'world 7,8,9' is not"));
        assertTrue(p.remove(0));
        assertFalse(p.remove(1));
        p.add(at("world", 5));
        String now = text(f);
        assertTrue(now, now.contains("my world 4 5 6") && now.contains("world 7,8,9") && now.contains("x: 1") && now.contains("world 5 64 0"));
        assertFalse(now, now.contains("world 1 2 3"));
        assertEquals("[my world 4 5 6, world 5 64 0]", points().list().toString());
    }

    @Test
    public void anEditOfTheRunningServerIsTaken() throws Exception {
        File f = write("points.yml", "points:\n- world 1 2 3\n", "UTF-8");
        Points p = points();
        write("points.yml", "points:\n- world 1 2 3\n- world 4 5 6\n", "UTF-8");
        p.add(at("world", 9));
        assertEquals("[world 1 2 3, world 4 5 6, world 9 64 0]", p.list().toString());
        assertTrue(text(f).contains("world 4 5 6"));
    }

    @Test
    public void aFileWithAnErrorIsCopiedBeforeItIsReplaced() throws Exception {
        for (String charset : new String[] {"UTF-8", "windows-1251"}) {
            for (File old : dir.getRoot().listFiles()) {
                assertTrue(old.delete());
            }
            File f = write("points.yml", "points:\n- \u043c\u0438\u0440 1 2 3\n" + (charset.equals("UTF-8") ? "  : : bad [\n" : ""), charset);
            byte[] bytes = Files.readAllBytes(f.toPath());
            Points p = points();
            assertEquals("[]", p.list().toString());
            p.add(at("world", 9));
            assertEquals(1, copies().length);
            org.junit.Assert.assertArrayEquals(bytes, Files.readAllBytes(copies()[0].toPath()));
            assertTrue(text(f).contains("world 9 64 0"));
        }
    }
}
