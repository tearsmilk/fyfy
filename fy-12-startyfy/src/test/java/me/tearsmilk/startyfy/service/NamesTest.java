package me.tearsmilk.startyfy.service;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;

public class NamesTest {

    private static final UUID ID = UUID.fromString("0f0e0d0c-0000-0000-0000-000000000001");

    @Test
    public void aNameIsNeverNull() {
        assertEquals("Steve", Names.pick("Steve", "steve", "STEVE", ID));
        assertEquals("after a restart the server may not know him: the name he had here last", "Steve", Names.pick(null, "Steve", "steve", ID));
        assertEquals("Steve", Names.pick("", "Steve", "steve", ID));
        assertEquals("what was typed", "steve", Names.pick(null, null, "steve", ID));
        assertEquals("0f0e0d0c", Names.pick(null, "", null, ID));
        assertEquals("?", Names.pick(null, null, null, null));
    }
}
