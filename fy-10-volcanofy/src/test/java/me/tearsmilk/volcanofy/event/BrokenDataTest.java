package me.tearsmilk.volcanofy.event;

import me.tearsmilk.volcanofy.util.SafeFile;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;

import static org.junit.Assert.assertTrue;

public class BrokenDataTest {
    @Rule public final TemporaryFolder dir = new TemporaryFolder();
    private static final Logger LOG = Logger.getAnonymousLogger();

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Object answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> answer);
    }
    @org.junit.BeforeClass public static void server() throws Exception {
        java.lang.reflect.Field f = org.bukkit.Bukkit.class.getDeclaredField("server");
        f.setAccessible(true);
        if (f.get(null) == null) f.set(null, fake(org.bukkit.Server.class, LOG));
    }
    private boolean anywhere(String text) throws Exception {
        for (File f : dir.getRoot().listFiles()) {
            if (new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains(text)) return true;
        }
        return false;
    }
    private void points(String text) throws Exception {
        Files.write(new File(dir.getRoot(), "points.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
        Points p = new Points(dir.getRoot(), LOG);
        p.load();
        p.add(new Location(fake(World.class, "world"), 1, 2, 3));
    }
    @Test public void pointsOfABrokenFileAreKept() throws Exception {
        points("points:\n- world 100 64 100\n  : : bad [\n");
        assertTrue(anywhere("world 100 64 100"));
    }
    @Test public void aBadPointLineIsKept() throws Exception {
        points("points:\n- world 1OO 64 100\n");
        assertTrue(anywhere("world 1OO 64 100"));
    }

    @Test public void aBrokenFileIsCopiedBeforeItIsReplaced() throws Exception {
        File f = new File(dir.getRoot(), "items.yml");
        SafeFile.writeYaml(f, "a: 1\n");
        SafeFile.writeYaml(f, "a: 2\n");
        org.junit.Assert.assertEquals(1, dir.getRoot().listFiles().length); // a good file needs no copy
        Files.write(f.toPath(), "items:\n  sword: precious\n  : : bad [\n".getBytes(StandardCharsets.UTF_8));
        SafeFile.writeYaml(f, "a: 3\n");
        assertTrue(anywhere("sword: precious"));
        org.junit.Assert.assertEquals("a: 3\n", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }
}
