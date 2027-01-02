package me.tearsmilk.minesfy.economy;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class StartyEconomyTest {

    @Test
    public void namesOfStartyFy() {
        assertEquals("me.tearsmilk.startyfy.api.", StartyEconomy.API);
        assertEquals("startyfy", new StartyEconomy().id());
    }
}
