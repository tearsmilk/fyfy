package me.tearsmilk.relogfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MessagesTest {

    @Test
    public void missingLinesComeFromTheBundledFile() {
        YamlConfiguration own = new YamlConfiguration();
        YamlConfiguration bundled = new YamlConfiguration();
        own.set("mine", "changed");
        bundled.set("mine", "original");
        bundled.set("fresh", "new line");
        own.setDefaults(bundled);
        Messages messages = new Messages(own);
        assertEquals("changed", messages.plain("mine"));
        assertEquals("new line", messages.plain("fresh"));
        assertEquals("", messages.plain("nowhere"));
    }
}
