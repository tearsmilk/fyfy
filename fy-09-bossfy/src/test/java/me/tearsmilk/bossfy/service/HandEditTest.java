package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.util.OwnedYaml;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Server;
import org.bukkit.configuration.InvalidConfigurationException;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Files the plugin writes and somebody edits by hand. */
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
    private BossFyPlugin plugin() throws Exception {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Field unsafe = type.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        BossFyPlugin p = (BossFyPlugin) type.getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), BossFyPlugin.class);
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

    private SavedItems items() {
        SavedItems s = new SavedItems(new OwnedYaml(new File(dir.getRoot(), "items.yml"), logger, Runnable::run, null));
        s.load();
        return s;
    }

    @Test
    public void aMistakeInItemsDoesNotCostTheItems() throws Exception {
        String bad = "items:\n  sword: a\n  : : bad [\n";
        write("items.yml", bad, "UTF-8");
        items().put("axe", "b");
        assertEquals(1, copies().length);
        assertEquals(bad, text(copies()[0]));
        assertTrue(log.toString(), log.toString().contains(copies()[0].getName()));
        assertEquals("[axe]", items().names().toString());
    }

    @Test
    public void aRepairedItemsFileIsTakenWithoutARestart() throws Exception {
        write("items.yml", "items:\n  sword: a\n  : : bad [\n", "UTF-8");
        SavedItems s = items();
        assertTrue(s.names().isEmpty());
        File f = write("items.yml", "items:\n  sword: a\n", "UTF-8");
        s.put("axe", "b"); // even before the reload
        assertEquals("[axe, sword]", s.names().toString());
        assertTrue(text(f), text(f).contains("sword: a"));
        assertEquals(0, copies().length);
        write("items.yml", "items:\n  bow: c\n", "UTF-8");
        s.load();
        assertEquals("[bow]", s.names().toString());
    }

    @Test
    public void placesInAnotherEncodingAreNotRead() throws Exception {
        String text = "npc:\n  guard:\n    world: world\n    at: 1 2 3\n    name: \u0421\u0442\u0440\u0430\u0436\n";
        write("places.yml", text, "UTF-8");
        Places good = new Places(plugin());
        good.load();
        assertFalse(good.broken());
        assertEquals(1, good.all(Places.Kind.NPC).size());
        write("places.yml", text, "windows-1251");
        Places bad = new Places(plugin());
        bad.load();
        assertTrue("the commands refuse to change it", bad.broken());
        assertTrue(log.toString(), log.toString().contains("UTF-8"));
    }

    @Test(expected = InvalidConfigurationException.class)
    public void aConfigInAnotherEncodingIsNotRewritten() throws Exception {
        SafeFile.text("# \u041f\u0440\u0438\u0432\u0435\u0442\n".getBytes("windows-1251"));
    }

    /** The player got the id of his licence. */
    @Test
    public void rewardsAndNumbersFollowToANewIdOnce() throws Exception {
        java.util.UUID old = new java.util.UUID(1, 1);
        java.util.UUID now = new java.util.UUID(2, 2);
        write("rewards.log", "+\tc1\t" + old + "\tMONEY\t5\tbuiltin\tBoss\t1\t\n+\tc2\t" + now + "\tMONEY\t6\tbuiltin\tBoss\t1\t\n"
                + "D\td1\t" + old + "\titem\tcore\n.\n", "UTF-8");
        write("stats.yml", "players:\n  " + old + ": {name: Ann, kills: 4, wins: 2, last-hits: 1, damage: 50.5}\n  "
                + now + ": {name: Ann, kills: 1, wins: 0, last-hits: 0, damage: 1.0}\n", "UTF-8");
        BossFyPlugin plugin = plugin();
        java.util.concurrent.ExecutorService writer = java.util.concurrent.Executors.newSingleThreadExecutor();
        writer.shutdown(); // then every task runs at once
        set(BossFyPlugin.class, plugin, "writer", writer);
        Claims claims = new Claims(plugin);
        claims.load();
        assertTrue(claims.move(old, now));
        assertFalse(claims.move(old, now));
        assertEquals(2, claims.of(now).size());
        Claims read = new Claims(plugin); // from the lines as they were written
        read.load();
        assertEquals(2, read.of(now).size());
        assertEquals(0, read.of(old).size());
        assertTrue("and back", read.move(now, old));
        assertEquals(2, read.of(old).size());
        assertTrue(text(new File(dir.getRoot(), "rewards.log")), text(new File(dir.getRoot(), "rewards.log")).contains("D\td1\t" + now));
        Stats stats = new Stats(plugin);
        stats.load();
        assertTrue(stats.move(old, now));
        assertFalse(stats.move(old, now));
        stats = new Stats(plugin);
        stats.load();
        assertEquals(5, stats.of(now, "").kills);
        assertEquals(51.5, stats.of(now, "").damage, 1e-9);
        assertEquals(0, stats.of(old, "").kills);
    }
}
