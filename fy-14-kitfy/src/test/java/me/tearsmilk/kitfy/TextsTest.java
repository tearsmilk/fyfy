package me.tearsmilk.kitfy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Both languages say the same things, and everything the code asks for is there. */
public class TextsTest {

    private static YamlConfiguration yaml(String name) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new File("src/main/resources/" + name));
        return y;
    }

    private static TreeSet<String> words(String text) {
        TreeSet<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("\\{[a-z-]+}").matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    @Test
    public void bothLanguages() throws Exception {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration en = yaml("messages_en_en.yml");
        assertEquals(ru.getKeys(true), en.getKeys(true));
        for (String key : ru.getKeys(true)) {
            if (!ru.isConfigurationSection(key)) {
                assertEquals(key, words(String.valueOf(ru.get(key))), words(String.valueOf(en.get(key))));
            }
        }
    }

    @Test
    public void everythingAskedForIsThere() throws Exception {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        List<File> files;
        try (Stream<java.nio.file.Path> all = Files.walk(new File("src/main/java").toPath())) {
            files = all.map(java.nio.file.Path::toFile).filter(File::isFile).collect(Collectors.toList());
        }
        int n = 0;
        for (File f : files) {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"((?:general|kit|box|list|ask|admin|import|gui)\\.[a-z-]+(?:\\.[a-z-]+)*)\"").matcher(text);
            while (m.find()) {
                if (!m.group(1).equals("kit.yml")) {
                    boolean setting = m.group(1).equals("import.auto") || m.group(1).equals("import.categories");
                    assertNotNull(f.getName() + ": " + m.group(1), (setting ? yaml("config.yml") : ru).get(m.group(1)));
                    n++;
                }
            }
            Matcher b = Pattern.compile("icons\\.button\\(p, \"([a-z]+)\", \"([a-z-]+)\"").matcher(text);
            while (b.find()) {
                assertTrue(b.group(), ru.isString("gui." + b.group(1) + "." + b.group(2) + ".name") || ru.isString("gui.common." + b.group(2) + ".name"));
                n++;
            }
        }
        assertTrue("the search finds nothing", n > 80);
    }
}
