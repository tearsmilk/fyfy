package me.tearsmilk.skillsfy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Both languages have the same texts with the same placeholders, and every text the code asks for is there. */
public class TextsTest {

    private static YamlConfiguration read(String name) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
        assertTrue(name, y.getKeys(true).size() > 100);
        return y;
    }

    private static Set<String> placeholders(YamlConfiguration y, String key) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("\\{[a-z_-]+}").matcher(String.valueOf(y.get(key)));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    @Test
    public void languagesAreTheSame() {
        YamlConfiguration ru = read("messages_ru_ru.yml");
        YamlConfiguration en = read("messages_en_en.yml");
        assertEquals(new TreeSet<>(ru.getKeys(true)), new TreeSet<>(en.getKeys(true)));
        for (String key : ru.getKeys(true)) {
            if (!ru.isConfigurationSection(key)) {
                assertEquals(key, placeholders(ru, key), placeholders(en, key));
                assertTrue(key + ": dark grey is hard to read", key.endsWith("title") || key.startsWith("gui.") || !String.valueOf(ru.get(key)).contains("&8"));
            }
            assertTrue(key + ": YAML makes a boolean of it", !key.matches("(.*\\.)?(true|false)"));
        }
    }

    @Test
    public void everyTextOfTheCodeExists() throws Exception {
        YamlConfiguration ru = read("messages_ru_ru.yml");
        List<Path> files;
        try (java.util.stream.Stream<Path> s = Files.walk(new File("src/main/java").toPath())) {
            files = s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
        Pattern call = Pattern.compile("(?:send|line|get|plain|raw|rawList|sendList)\\((?:[a-zA-Z().]+, )?((?:[^\"\\n;]{0,60}\\? ?)?\"[a-z][a-z.-]+\"(?: : (?:[^\"\\n;]{0,40}\\? ?)?\"[a-z.-]+\")*)");
        Pattern text = Pattern.compile("\"([a-z]+(?:\\.[a-z-]+)+)\"");
        Set<String> missing = new TreeSet<>();
        int found = 0;
        for (Path f : files) {
            Matcher m = call.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8).replaceAll("getConfig\\(\\)\\.[a-zA-Z]+\\(", "config["));
            while (m.find()) {
                Matcher t = text.matcher(m.group(1));
                while (t.find()) {
                    found++;
                    if (!ru.contains(t.group(1))) {
                        missing.add(f.getFileName() + ": " + t.group(1));
                    }
                }
            }
        }
        assertTrue("found " + found, found > 60);
        assertEquals(new TreeSet<>(), missing);
    }

    @Test
    public void everyCommandHasHelpAndEveryGestureAName() throws Exception {
        YamlConfiguration ru = read("messages_ru_ru.yml");
        for (String[] x : new String[][] {{"UserCommands", "skills"}, {"AdminCommands", "skillsfy"}}) {
            String code = new String(Files.readAllBytes(new File("src/main/java/me/tearsmilk/skillsfy/command/" + x[0] + ".java").toPath()), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("(?:(?<![.\\w])add\\(|new Sub\\()\"([a-z]+)\"").matcher(code);
            int n = 0;
            while (m.find()) {
                n++;
                assertTrue(m.group(1), ru.isString("help." + x[1] + "." + m.group(1)));
            }
            assertTrue(n > 8);
        }
        me.tearsmilk.skillsfy.perk.PerkBook.GESTURES.forEach(g -> assertTrue(g, ru.isString("perk.gesture." + g)));
    }
}
