package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.util.SafeFile;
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

import static org.junit.Assert.assertEquals;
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

    private Points loaded(String text) throws Exception {
        hand(text);
        Points p = new Points(dir.getRoot(), LOG);
        p.load();
        return p;
    }
    private void hand(String text) throws Exception {
        Files.write(new File(dir.getRoot(), "points.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
    private String disk() {
        return String.valueOf(org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new File(dir.getRoot(), "points.yml")).get("points"));
    }
    @Test public void onePointNeedsNoList() throws Exception {
        Points p = loaded("points: \"my world 1 2 3\"\n");
        assertEquals("[my world 1 2 3]", p.list().toString());
        p.add(new Location(fake(World.class, "world"), 1, 2, 3));
        assertEquals("[my world 1 2 3, world 1 2 3]", disk());
    }
    @Test public void whatIsNoPointStaysInTheFile() throws Exception {
        points("points:\n- world: 5 6 7\n- world 9 9 9\n");
        assertEquals("[{world=5 6 7}, world 9 9 9, world 1 2 3]", disk()); // in the order of the owner
    }
    @Test public void aPointAddedByHandStays() throws Exception {
        Points p = loaded("points:\n- world 1 1 1\n");
        hand("points:\n- world 1 1 1\n- world 2 2 2\n");
        p.add(new Location(fake(World.class, "world"), 1, 2, 3));
        assertEquals("[world 1 1 1, world 2 2 2, world 1 2 3]", disk());
        assertEquals(3, p.list().size());
    }
    @Test public void removeTakesThePointTheAdminHasSeen() throws Exception {
        Points p = loaded("points:\n- world 1 1 1\n- world 2 2 2\n");
        hand("points:\n- world 0 0 0\n- world 1 1 1\n- world 2 2 2\n");
        assertTrue(p.remove(1));
        assertEquals("[world 0 0 0, world 1 1 1]", disk());
        hand("points:\n- world 0 0 0\n");
        assertTrue(p.remove(1)); // the owner has taken it out himself, it is gone as the admin wants
        org.junit.Assert.assertFalse(p.remove(1));
        assertEquals("[world 0 0 0]", disk());
        assertEquals("[world 0 0 0]", p.list().toString());
    }
    @Test public void aBrokenEditOfPointsIsCopiedAndTheKnownPointsStay() throws Exception {
        Points p = loaded("points:\n- world 1 1 1\n");
        hand("points:\n- world 1 1 1\n- world 2 2 2\n  : : bad [\n");
        p.add(new Location(fake(World.class, "world"), 1, 2, 3));
        assertEquals("[world 1 1 1, world 1 2 3]", disk());
        assertTrue(anywhere("world 2 2 2"));
    }

    @Test public void ofTwoEqualPointsTheChosenOneGoes() throws Exception {
        Points p = loaded("points:\n- world 1 1 1\n- note\n- world 2 2 2\n- world 1 1 1\n");
        assertTrue(p.remove(2));
        assertEquals("[world 1 1 1, note, world 2 2 2]", disk());
        assertTrue(p.remove(0));
        assertEquals("[note, world 2 2 2]", disk());
    }
    @Test public void aReadErrorKeepsThePoints() throws Exception {
        Points p = loaded("points:\n- world 1 1 1\n");
        File f = new File(dir.getRoot(), "points.yml"), away = new File(dir.getRoot(), "away");
        assertTrue(f.renameTo(away) && f.mkdir());
        p.load();
        assertEquals(1, p.list().size());
        p.add(new Location(fake(World.class, "world"), 1, 2, 3));
        assertTrue(f.isDirectory() && f.delete() && away.renameTo(f));
        p.load();
        assertEquals("[world 1 1 1, world 1 2 3]", disk());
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
