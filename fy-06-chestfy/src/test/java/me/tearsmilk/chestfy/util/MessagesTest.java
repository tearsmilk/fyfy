package me.tearsmilk.chestfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MessagesTest {

    private static YamlConfiguration yaml(String... lines) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(String.join("\n", lines));
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return yaml;
    }

    /** The file of an older version: some texts, lists and whole sections are not in it yet. */
    private static Messages old() {
        YamlConfiguration own = yaml("shop: {old: mine, silent: ''}", "gui: {buy: {lore: [one]}}");
        own.setDefaults(yaml("prefix: '> '", "shop: {old: theirs, silent: loud, fresh: new}",
                "gui: {buy: {lore: [two], extra: [a, b]}, fresh: {name: button, lore: [c]}}", "words: {SWORD: blade}"));
        return new Messages(own);
    }

    @Test
    public void missingTextsComeFromTheBundledFile() {
        Messages m = old();
        assertEquals("new", m.raw("shop.fresh", "shop.fresh"));
        assertEquals("button", m.raw("gui.fresh.name", "fresh"));
        assertEquals("new", m.plain("shop.fresh"));
        assertEquals("new", m.get("shop.fresh"));
        assertEquals("shop.nowhere", m.get("shop.nowhere"));
        assertEquals("", m.plain("shop.nowhere"));
    }

    @Test
    public void missingListsToo() {
        Messages m = old();
        assertEquals(Collections.singletonList("one"), m.rawList("gui.buy.lore"));
        assertEquals(Arrays.asList("a", "b"), m.rawList("gui.buy.extra"));
        assertEquals(Collections.singletonList("c"), m.rawList("gui.fresh.lore"));
        assertEquals(Collections.emptyList(), m.rawList("gui.nowhere"));
    }

    @Test
    public void ownTextsWinAndMayBeEmpty() {
        assertEquals("mine", old().get("shop.old"));
        assertEquals("", old().get("shop.silent"));
    }

    @Test
    public void missingSectionsToo() {
        assertEquals("blade", old().section("words").getString("SWORD"));
        assertNull(old().section("nowhere"));
    }

    @Test
    public void bothLanguagesHaveTheSameTexts() {
        assertEquals(keys("ru_ru"), keys("en_en"));
    }

    private static Set<String> keys(String language) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages_" + language + ".yml"));
        Set<String> keys = new TreeSet<>(yaml.getKeys(true));
        keys.removeIf(key -> key.startsWith("search-words"));
        return keys;
    }
}
