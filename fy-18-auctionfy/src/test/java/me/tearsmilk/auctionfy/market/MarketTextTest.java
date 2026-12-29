package me.tearsmilk.auctionfy.market;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class MarketTextTest {

    @Test
    public void wholeLinesDisappearOrSplit() {
        List<String> lore = List.of("", "┃ Цена: {price}", "{unit}", "", "{hints}");
        assertEquals(List.of("", "┃ Цена: 594", "┃ За 1: 99", "", "ЛКМ", "ПКМ"),
                MarketText.fill(lore, "price", "594", "unit", "┃ За 1: {unit-price}", "unit-price", "99", "hints", "ЛКМ\nПКМ"));
        assertEquals(List.of("", "┃ Цена: 5", "", "ЛКМ"), MarketText.fill(lore, "price", "5", "unit", "", "hints", "ЛКМ"));
    }

    @Test
    public void unknownWholeLineStays() {
        assertEquals(List.of("{nothing}"), MarketText.fill(List.of("{nothing}")));
    }

    @Test
    public void plurals() {
        List<String> line = List.of("купить {n} {n|штуку|штуки|штук}");
        assertEquals(List.of("купить 1 штуку"), MarketText.fill(line, "n", "1"));
        assertEquals(List.of("купить 3 штуки"), MarketText.fill(line, "n", "3"));
        assertEquals(List.of("купить 12 штук"), MarketText.fill(line, "n", "12"));
    }

    @Test
    public void timeLeft() {
        String h = "{n}ч. ", m = "{n}мин. ", s = "{n}сек.";
        assertEquals("11ч. 59мин. 36сек.", MarketText.left((11 * 3600 + 59 * 60 + 36) * 1000L, h, m, s));
        assertEquals("29мин. 1сек.", MarketText.left((29 * 60 + 0) * 1000L + 400, h, m, s));
        assertEquals("2ч. 0мин. 5сек.", MarketText.left((2 * 3600 + 5) * 1000L, h, m, s));
        assertEquals("0сек.", MarketText.left(-10, h, m, s));
    }
}
