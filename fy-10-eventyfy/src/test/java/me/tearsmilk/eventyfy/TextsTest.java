package me.tearsmilk.eventyfy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Both languages say the same, and nothing the code asks for is missing. */
public class TextsTest {

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static Set<String> keys(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> tags(YamlConfiguration y, String key) {
        Matcher m = Pattern.compile("\\{([a-z-]+)}").matcher(y.isList(key) ? String.join("\n", y.getStringList(key)) : String.valueOf(y.get(key)));
        Set<String> out = new TreeSet<>();
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    @Test
    public void languagesHaveTheSameKeysAndPlaceholders() {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration en = yaml("messages_en_en.yml");
        assertTrue(keys(ru).size() > 200);
        Set<String> onlyRu = keys(ru);
        onlyRu.removeAll(keys(en));
        Set<String> onlyEn = keys(en);
        onlyEn.removeAll(keys(ru));
        assertEquals("only in one language", "[] []", onlyRu + " " + onlyEn);
        List<String> bad = new ArrayList<>();
        for (String k : keys(ru)) {
            if (!tags(ru, k).equals(tags(en, k))) {
                bad.add(k + ": " + tags(ru, k) + " and " + tags(en, k));
            }
        }
        assertEquals(new ArrayList<>(), bad);
    }

    @Test
    public void noDarkGreyAndNoLeftovers() {
        for (String f : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            YamlConfiguration y = yaml(f);
            for (String k : keys(y)) {
                String text = String.valueOf(y.get(k));
                assertTrue(f + " " + k + ": " + text, !text.contains("&8") && !text.contains("&0") && !text.contains("TODO"));
                assertTrue(f + " " + k, !f.contains("en_en") || !text.matches("(?s).*[а-яА-Я].*"));
            }
        }
    }

    private static Map<String, String> sources() throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> all = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : all.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                out.put(p.getFileName().toString(), new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    public void everyTextOfTheCodeExists() throws IOException {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        Pattern call = Pattern.compile("(?:messages\\(\\)\\s*\\.(?:send|get|raw|plain|rawList|line|sendList)|\\bsay|\\btext)\\((?:[\\w.()]+, *)?\"([a-z][\\w-]*\\.[\\w.-]*)\"( \\+)?");
        List<String> bad = new ArrayList<>();
        int[] n = {0};
        sources().forEach((file, code) -> {
            Matcher m = call.matcher(code);
            while (m.find()) {
                n[0]++;
                boolean prefix = m.group(2) != null;
                String key = m.group(1);
                String at = prefix ? key.substring(0, key.lastIndexOf('.')) : key;
                if (!ru.contains(at)) {
                    bad.add(file + ": " + key);
                }
            }
        });
        assertTrue("found " + n[0], n[0] > 60);
        assertEquals(new ArrayList<>(), bad);
    }

    /** Every button has a name in the texts, and every look of menus.yml belongs to a button. */
    @Test
    public void everyButtonHasTexts() throws IOException {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration looks = yaml("menus.yml");
        Pattern call = Pattern.compile("icons\\.(button|text)\\((?:[^\"]*?, )?player?, (?:\"([a-z]+)\"|menu\\(\"([a-z]+)\", [\\w.]+\\)), \"([a-z-]+)\"");
        Set<String> known = new TreeSet<>();
        List<String> bad = new ArrayList<>();
        sources().forEach((file, code) -> {
            Matcher m = call.matcher(code);
            while (m.find()) {
                // menu("shop", event) stands for "shop" and "shop.tree"
                for (String menu : m.group(2) != null ? new String[] {m.group(2)} : new String[] {m.group(3), m.group(3) + ".tree"}) {
                    known.add(menu + "." + m.group(4));
                    if (!ru.contains("gui." + menu + "." + m.group(4) + ".name") && !ru.contains("gui.common." + m.group(4) + ".name")) {
                        bad.add(file + ": " + menu + "." + m.group(4));
                    }
                }
            }
        });
        assertTrue("found " + known, known.size() > 25 && known.contains("catalog.tree.kind") && known.contains("shop.tree.any"));
        assertEquals(new ArrayList<>(), bad);
        for (String k : keys(looks)) {
            String button = k.substring(k.lastIndexOf('.') + 1);
            String menu = k.substring(0, k.lastIndexOf('.'));
            boolean glass = Arrays.asList("frame", "corner").contains(button);
            assertTrue("menus.yml: " + k, ru.contains("gui." + (glass ? menu + ".title" : k + ".name")));
        }
    }
}
