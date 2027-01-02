package me.tearsmilk.enchantfy.command;

import me.tearsmilk.enchantfy.enchant.Chances;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Kind;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class LevelWordTest {

    @Test
    public void words() {
        EnchantType m = new EnchantType("mending", Kind.MENDING, List.of(1, 2, 4), null, List.of(), Chances.DEFAULT, Map.of(), null);
        assertEquals(4, EnchantCommand.level(m, "full"));
        assertEquals(1, EnchantCommand.level(m, "min"));
        assertEquals(2, EnchantCommand.level(m, "2"));
        assertEquals(4, EnchantCommand.level(m, "IV"));
        assertEquals(-1, EnchantCommand.level(m, "seven"));
    }
}
