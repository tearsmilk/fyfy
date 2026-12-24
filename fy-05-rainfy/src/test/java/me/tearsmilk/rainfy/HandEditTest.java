package me.tearsmilk.rainfy;

import me.tearsmilk.rainfy.core.QueuedRain;
import me.tearsmilk.rainfy.core.RainQueue;
import me.tearsmilk.rainfy.core.RainService;
import me.tearsmilk.rainfy.zone.Zones;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLogger;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** zones.yml in another encoding, queue.yml that cannot be written. */
public class HandEditTest {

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

    /** The plugin without a server: only its folder, its logger and an empty config. */
    private RainFyPlugin plugin() throws Exception {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Field unsafe = type.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        RainFyPlugin p = (RainFyPlugin) type.getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), RainFyPlugin.class);
        set(JavaPlugin.class, p, "dataFolder", dir.getRoot());
        set(JavaPlugin.class, p, "newConfig", new YamlConfiguration());
        set(JavaPlugin.class, p, "description", new PluginDescriptionFile("Test", "1", "a.B"));
        set(JavaPlugin.class, p, "server", Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[] {Server.class}, (o, m, a) -> logger));
        set(JavaPlugin.class, p, "logger", new PluginLogger(p));
        return p;
    }

    private static void set(Class<?> type, Object of, String field, Object value) throws Exception {
        Field f = type.getDeclaredField(field);
        f.setAccessible(true);
        f.set(of, value);
    }

    @Test
    public void zonesInAnotherEncodingAreCopiedBeforeTheyAreReplaced() throws Exception {
        String text = "zones:\n  a:\n    type: radius\n    name: \u041f\u043b\u0430\u0442\u043e\n    world: world\n    center: [0.5, 0.5]\n    radius: 9.0\n";
        File f = write("zones.yml", text, "UTF-8");
        Zones z = new Zones(plugin());
        z.load();
        assertEquals("\u041f\u043b\u0430\u0442\u043e", z.get("a").name);
        write("zones.yml", text, "windows-1251");
        byte[] bytes = Files.readAllBytes(f.toPath());
        z.load();
        assertEquals(null, z.get("a"));
        assertTrue(log.toString(), log.toString().contains("UTF-8"));
        assertArrayEquals("a reload changes nothing", bytes, Files.readAllBytes(f.toPath()));
        assertTrue(z.saveRegions("b", "B", "world", java.util.Arrays.asList("spawn")));
        assertEquals(1, copies().length);
        assertArrayEquals(bytes, Files.readAllBytes(copies()[0].toPath()));
    }

    @Test
    public void aPaidOrderThatCannotBeWrittenIsPaidBack() throws Exception {
        RainFyPlugin plugin = plugin();
        for (Field f : RainFyPlugin.class.getDeclaredFields()) {
            if (f.getType() == RainService.class) {
                set(RainFyPlugin.class, plugin, f.getName(), new RainService(plugin));
            }
        }
        RainQueue queue = new RainQueue(plugin);
        int[] money = {100};
        QueuedRain order = new QueuedRain("coins", null, new java.util.UUID(1, 1), "Ann", 30, "builtin");
        File tmp = new File(dir.getRoot(), "queue.yml.tmp");
        assertTrue(tmp.mkdir()); // the write fails
        assertEquals(RainQueue.Result.NOT_SAVED, queue.offer(order, () -> (money[0] -= 30) >= 0, () -> money[0] += 30));
        assertEquals(100, money[0]);
        assertEquals(0, queue.size());
        assertTrue(tmp.delete());
        assertEquals(RainQueue.Result.ACCEPTED, queue.offer(order, () -> (money[0] -= 30) >= 0, () -> money[0] += 30));
        assertEquals(70, money[0]);
        assertEquals(1, new RainQueue(plugin).size());
    }

    @Test
    public void ordersFollowToANewId() throws Exception {
        RainFyPlugin plugin = plugin();
        for (Field f : RainFyPlugin.class.getDeclaredFields()) {
            if (f.getType() == RainService.class) {
                set(RainFyPlugin.class, plugin, f.getName(), new RainService(plugin));
            }
        }
        java.util.UUID old = new java.util.UUID(1, 1);
        java.util.UUID now = new java.util.UUID(2, 2);
        RainQueue queue = new RainQueue(plugin);
        QueuedRain order = new QueuedRain("coins", null, old, "Ann", 30, "builtin");
        assertEquals(RainQueue.Result.ACCEPTED, queue.offer(order, () -> true, () -> { }));
        queue.owe(new QueuedRain("coins", null, old, "Ann", 5, "builtin"));
        assertTrue(queue.move(old, now));
        assertFalse(queue.move(old, now));
        RainQueue read = new RainQueue(plugin);
        assertEquals(now, read.all().get(0).buyer);
        assertEquals(now, read.owed().get(0).buyer);
        assertTrue("and back", read.move(now, old));
        assertEquals(old, new RainQueue(plugin).all().get(0).buyer);
    }
}
