package me.tearsmilk.systematic.util;

import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;

public class IdentityMovesTest {

    /** The class is the same in every plugin of the family: a copy must not rename the package it asks. */
    @Test
    public void whomItAsks() throws Exception {
        Field api = IdentityMoves.class.getDeclaredField("API");
        api.setAccessible(true);
        assertEquals("me.tearsmilk.startyfy.api.", api.get(null));
    }
}
