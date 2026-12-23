package me.tearsmilk.rainfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MessagesTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    /** A file made by an older version lacks the newer texts. */
    @Test
    public void missingTextsComeFromTheBundledFile() throws Exception {
        YamlConfiguration old = yaml("shop: {title: mine, none: ''}");
        old.setDefaults(yaml("shop: {title: bundled, none: bundled, added: new text, lore: [one, two]}"));
        YamlConfiguration rains = yaml("coins: {name: My coins}");
        rains.setDefaults(yaml("coins: {name: Coins, top: Best}"));
        Messages messages = new Messages(old, rains);
        assertEquals("mine", messages.raw("shop.title", "code"));
        assertEquals("", messages.raw("shop.none", "code"));
        assertEquals("new text", messages.raw("shop.added", "code"));
        assertEquals("new text", messages.plain("shop.added"));
        assertEquals("new text", messages.get("shop.added"));
        assertEquals(Arrays.asList("one", "two"), messages.rawList("shop.lore"));
        assertEquals("code", messages.raw("shop.unknown", "code"));
        assertEquals("", messages.plain("shop.unknown"));
        assertEquals(Collections.emptyList(), messages.rawList("shop.unknown"));
        assertEquals("My coins, Best, coins.none", messages.rainText("{lang:coins.name}, {lang:coins.top}, {lang:coins.none}"));
    }

    @Test
    public void bothLanguagesAreCompleteAndHaveTheSamePlaceholders() throws Exception {
        YamlConfiguration ru = bundled("ru_ru");
        YamlConfiguration en = bundled("en_en");
        assertEquals(ru.getKeys(true), en.getKeys(true));
        for (String key : ru.getKeys(true)) {
            if (!ru.isConfigurationSection(key)) {
                assertEquals(key, placeholders(ru.get(key)), placeholders(en.get(key)));
            }
        }
    }

    @Test
    public void textsNamedInTheCodeExist() throws Exception {
        YamlConfiguration ru = bundled("ru_ru");
        Pattern call = Pattern.compile("(?:messages\\(\\)\\.(?:send|get|plain|raw|rawList|sendList)\\((?:[a-z]+, )?|return |\\? |: )\"([a-z]+(?:\\.[a-z][a-z-]*)+)\"");
        List<Path> files;
        try (Stream<Path> all = Files.walk(new File("src/main/java").toPath())) {
            files = all.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
        int found = 0;
        for (Path file : files) {
            Matcher m = call.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            while (m.find()) {
                if (ru.isConfigurationSection(m.group(1).substring(0, m.group(1).indexOf('.')))) {
                    assertTrue(file.getFileName() + ": " + m.group(1), ru.contains(m.group(1)));
                    found++;
                }
            }
        }
        assertTrue("found " + found, found > 60);
    }

    private static YamlConfiguration bundled(String language) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(new File("src/main/resources/lang/messages_" + language + ".yml"));
        return yaml;
    }

    private static Set<String> placeholders(Object text) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("\\{[a-z_-]+}").matcher(String.valueOf(text));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }
}
