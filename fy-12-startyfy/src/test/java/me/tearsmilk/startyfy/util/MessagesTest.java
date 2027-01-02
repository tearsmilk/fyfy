package me.tearsmilk.startyfy.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MessagesTest {

    @Test
    public void whatAPlayerTypesStaysText() {
        assertEquals("\u00a7aSteve: &c<red>{name} %x%", Messages.format(null, "&a{name}: {text}", "name", "Steve", "text", Messages.literal("&c<red>{name} %x%")));
        assertEquals("one {b} two", Messages.format(null, "one {a} two", "a", Messages.literal("{b}"), "b", Messages.literal("x")));
        assertEquals("&c", Messages.format(null, "{a}", "a", Messages.literal("\u00a7c")));
    }
}
