package me.tearsmilk.meteorfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MessagesTest {

    /** A language file from an older version has no new keys: the bundled texts fill the gaps. */
    @Test
    public void missingKeysComeFromTheBundledFile() {
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.set("a.new", "bundled");
        bundled.set("a.off", "bundled");
        YamlConfiguration user = new YamlConfiguration();
        user.set("a.off", "");
        user.setDefaults(bundled);
        Messages m = new Messages(user);
        assertEquals("bundled", m.raw("a.new", "x"));
        assertEquals("bundled", m.plain("a.new"));
        assertEquals("bundled", m.get("a.new"));
        assertEquals("", m.raw("a.off", "x"));
        assertEquals("x", m.raw("a.none", "x"));
    }
}
