package me.tearsmilk.startyfy.brand;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BrandTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> log = new ArrayList<>();

    // ---------------------------------------------------------------- names

    @Test
    public void textsOfAnotherName() {
        String t = "StartyFy: /starty on x, /starty reload, plugins/StartyFy/icons, /startyfy:home, %startyfy_auth%, startyfy.admin, /startyx, /starty";
        assertEquals("My: /my on x, /my reload, plugins/My/icons, /my:home, %my_auth%, startyfy.admin, /startyx, /my", Brand.text(t, "My", "my", "my"));
        assertEquals("a $1 name", "/$1", Brand.text("/starty", "$1", "x", "$1"));
    }

    @Test
    public void wordsOfCommands() {
        assertEquals("home", Brand.bare("startyfy:home"));
        assertEquals("home", Brand.bare(Brand.ID + ":home"));
        assertEquals("other:home", Brand.bare("other:home"));
        assertEquals("startyfy", Brand.key("wand").getNamespace());
    }

    /** What lies in items and players must be found by every build. */
    @Test
    public void noKeyWithTheNameOfThePlugin() throws IOException {
        for (File f : java()) {
            assertFalse(f.getPath(), text(f).contains("new NamespacedKey(plugin"));
        }
    }

    @Test
    public void onlyLatinCommands() throws Exception {
        Pattern words = Pattern.compile("(?:\\bcommand|\\bcmd|make\\.apply|self|sky)\\(([^;>]*?)\\)(?:\\.|;| ->)");
        Pattern cyrillic = Pattern.compile("[\\u0400-\\u04ff]");
        int n = 0;
        for (File f : java()) {
            Matcher m = words.matcher(text(f));
            while (m.find()) {
                n++;
                assertFalse(f.getName() + ": " + m.group(), cyrillic.matcher(m.group(1)).find());
            }
        }
        assertTrue("the search finds the commands: " + n, n > 60);
        for (String name : new String[] {"commands.yml", "plugin.yml"}) {
            for (String line : text(new File("src/main/resources/" + name)).split("\n")) {
                String code = name.equals("commands.yml") && line.contains("home:") ? line : line.replaceFirst("#.*", "");
                assertFalse(line, cyrillic.matcher(code).find());
            }
        }
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            for (File f : new File("src/main/resources/lang/" + lang).listFiles()) {
                YamlConfiguration y = new YamlConfiguration();
                y.load(f);
                for (String key : y.getKeys(true)) {
                    if (key.startsWith("usage.")) {
                        assertFalse(f.getName() + " " + key, Pattern.compile("(?:^|[|<\\[ ])/?[\\u0400-\\u04ff]+\\|[a-z]").matcher(String.valueOf(y.get(key)).replaceAll("<[^>]*>", "")).find());
                    }
                }
            }
        }
    }

    private static List<File> java() throws IOException {
        try (Stream<Path> all = Files.walk(new File("src/main/java").toPath())) {
            return all.map(Path::toFile).filter(File::isFile).collect(Collectors.toList());
        }
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- the folder

    private File old() throws IOException {
        File old = new File(dir.getRoot(), "StartyFy");
        write(old, "config.yml", "language: ru_ru\n");
        write(old, "data/homes.txt", "x\t.\n");
        write(old, "data/world-things/a/b.dat", new String(new char[200_000]).replace('\0', 'z'));
        write(old, "modules/motd.yml", "");
        assertTrue(new File(old, "schematics").mkdirs());
        return old;
    }

    private static void write(File folder, String name, String text) throws IOException {
        File f = new File(folder, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static TreeMap<String, String> all(File folder) throws IOException {
        TreeMap<String, String> out = new TreeMap<>();
        try (Stream<Path> files = Files.walk(folder.toPath())) {
            for (Path p : files.collect(Collectors.toList())) {
                out.put(folder.toPath().relativize(p).toString(), Files.isDirectory(p) ? "dir" : new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    public void everythingIsTakenOver() throws IOException {
        File old = old();
        File now = new File(dir.getRoot(), "Mine");
        TreeMap<String, String> before = all(old);
        assertEquals(4, Folder.take(old, now, 77, log::add));
        TreeMap<String, String> after = all(now);
        assertTrue(after.remove(Folder.DONE).contains("StartyFy"));
        assertEquals(before, after);
        assertEquals("the old one is kept whole", before, all(new File(dir.getRoot(), "StartyFy-moved-77")));
        assertFalse(old.exists());
        assertEquals(2, dir.getRoot().list().length);
        assertEquals("only once", Folder.NOTHING, Folder.take(old, now, 78, log::add));
        write(old, "data/homes.txt", "somebody has put it there again");
        assertEquals("the new data counts", Folder.NOTHING, Folder.take(old, now, 79, log::add));
    }

    /** The owner has copied his config there before the first start. */
    @Test
    public void settingsDoNotCostTheData() throws IOException {
        File old = old();
        File now = new File(dir.getRoot(), "Mine");
        write(now, "config.yml", "language: en_en\n");
        assertEquals(4, Folder.take(old, now, 1, log::add));
        assertEquals("x\t.\n", text(new File(now, "data/homes.txt")));
        assertEquals("language: en_en\n", text(new File(dir.getRoot(), "Mine-before-move-1/config.yml")));
        assertTrue(log.toString(), log.get(0).contains("Mine-before-move-1"));
    }

    @Test
    public void twoFoldersWithData() throws IOException {
        File old = old();
        File now = new File(dir.getRoot(), "Mine");
        write(now, "data/rubies.txt", "y");
        TreeMap<String, String> a = all(old);
        TreeMap<String, String> b = all(now);
        try {
            Folder.take(old, now, 1, log::add);
            fail("nobody can know which one is right");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("both folders"));
        }
        assertEquals(a, all(old));
        assertEquals(b, all(now));
    }

    @Test
    public void nothingToTake() throws IOException {
        File old = new File(dir.getRoot(), "StartyFy");
        write(old, "config.yml", "only settings");
        File now = new File(dir.getRoot(), "Mine");
        write(now, "data/rubies.txt", "y");
        assertEquals(Folder.NOTHING, Folder.take(old, now, 1, log::add));
        assertTrue(old.exists());
        assertEquals(Folder.NOTHING, Folder.take(new File(dir.getRoot(), "Nothing"), new File(dir.getRoot(), "Other"), 1, log::add));
        assertFalse(new File(dir.getRoot(), "Other").exists());
    }

    /** The server died while it was copying. */
    @Test
    public void halfACopy() throws IOException {
        File old = old();
        File now = new File(dir.getRoot(), "Mine");
        write(new File(dir.getRoot(), "Mine.copying"), "data/homes.txt", "half");
        write(new File(dir.getRoot(), "Mine.copying"), "strange.txt", "x");
        TreeMap<String, String> before = all(old);
        assertTrue(now.mkdirs()); // an empty one does not count
        assertEquals(4, Folder.take(old, now, 5, log::add));
        TreeMap<String, String> after = all(now);
        after.remove(Folder.DONE);
        assertEquals(before, after);
        assertEquals(Arrays.asList("Mine", "StartyFy-moved-5"), Arrays.stream(dir.getRoot().list()).sorted().collect(Collectors.toList()));
    }

    @Test
    public void theSamePluginTwice() throws IOException {
        String[][] jars = {{"a.jar", "name: StartyFy\nversion: 1\nmain: x.Main\n"}, {"b.JAR", "main: x.Main\r\nname: Mine\r\n"}, {"c.jar", "name: Other\nmain: x.Mainly\n"}, {"d.jar", null}};
        for (String[] j : jars) {
            try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(new File(dir.getRoot(), j[0]).toPath()))) {
                out.putNextEntry(new java.util.zip.ZipEntry(j[1] == null ? "x" : "plugin.yml"));
                out.write(String.valueOf(j[1]).getBytes(StandardCharsets.UTF_8));
            }
        }
        write(dir.getRoot(), "e.jar", "not a jar");
        assertEquals(Arrays.asList("a.jar"), Folder.twins(dir.getRoot(), "x.Main", "Mine"));
        assertEquals(Arrays.asList("b.JAR"), Folder.twins(dir.getRoot(), "x.Main", "StartyFy"));
    }

    /** Then the plugin must not start, and nothing looks like a finished folder. */
    @Test
    public void aFileThatCannotBeCopied() throws IOException {
        File old = old();
        File now = new File(new File(dir.getRoot(), "file"), "Mine");
        Files.write(now.getParentFile().toPath(), new byte[0]);
        TreeMap<String, String> before = all(old);
        try {
            Folder.take(old, now, 5, log::add);
            fail();
        } catch (IOException e) {
            assertEquals(before, all(old));
        }
    }
}
