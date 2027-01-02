package me.tearsmilk.auctionfy.hook;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LanguageTest {

    @Test
    public void onlyNamesOfThings() {
        var names = Language.read("{\"item.minecraft.diamond\": \"Алмаз\", \"block.minecraft.dirt\": \"Земля\", \"menu.quit\": \"Выйти\", \"item.minecraft.potion.effect.swiftness\": \"Зелье стремительности\"}");
        assertEquals(3, names.size());
        assertEquals("Алмаз", names.get("item.minecraft.diamond"));
    }
}
