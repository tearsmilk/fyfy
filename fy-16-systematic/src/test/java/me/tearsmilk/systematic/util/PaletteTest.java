package me.tearsmilk.systematic.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class PaletteTest {

    @Test
    public void namesBecomeColours() throws Exception {
        YamlConfiguration own = new YamlConfiguration();
        own.loadFromString("accent: \"#010203\"\nbad: red\nmine: 'AABBCC'");
        YamlConfiguration jar = new YamlConfiguration();
        jar.loadFromString("accent: \"#7CC7FF\"\nbad: \"#E08A8A\"\ntitle-end: \"#A9B8C4\"");
        List<String> problems = new ArrayList<>();
        Palette.load(own, jar, problems);
        assertEquals("&#0102035$ &#E08A8A! &#AABBCC", Palette.apply("{#accent}5$ {#bad}! {#mine}"));
        assertEquals("<gradient:#010203:#A9B8C4>&lX</gradient> &#A9B8C4", Palette.apply("<gradient:{#accent}:{#title-end}>&lX</gradient> {#title-end}"));
        assertEquals("a name nobody knows is seen", "{#nobody} {name}", Palette.apply("{#nobody} {name}"));
        assertEquals(problems.toString(), 1, problems.size());
    }
}
