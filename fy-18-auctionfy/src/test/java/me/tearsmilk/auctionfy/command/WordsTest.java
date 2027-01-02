package me.tearsmilk.auctionfy.command;

import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WordsTest {

    private static final List<String> ON_SALE = List.of("Яйцо призыва аксолотля", "Яйцо призыва зомби", "Алмазный меч", "Трапка", "трапка", "Ёлка", "Diamond Sword");

    private static List<String> c(String... typed) {
        return Words.complete(ON_SALE, typed);
    }

    @Test
    public void plain() {
        assertEquals("ёлка".replace('ё', 'е'), Words.plain("§aЁЛКА"));
        assertEquals("меч дракона", Words.plain("&#FFD54F&lМеч   §x§f§f§d§5§4§fдракона "));
        assertEquals("", Words.plain(null));
    }

    @Test
    public void matching() {
        Set<String> egg = Set.of("яйцо призыва аксолотля", "axolotl spawn egg");
        assertTrue(Words.matches(egg, "яйцо"));
        assertTrue(Words.matches(egg, "Яйцо Акс"));
        assertTrue(Words.matches(egg, "призыва аксолотля"));
        assertTrue(Words.matches(egg, "spawn egg"));
        assertTrue(Words.matches(egg, "AXOLOTL"));
        assertTrue(Words.matches(egg, ""));
        assertFalse(Words.matches(egg, "яйцо egg")); // words of one name, not of two
        assertFalse(Words.matches(egg, "меч"));
        assertTrue(Words.matches(Set.of("Ёлка"), "елка"));
        assertTrue(Words.matches(Set.of("§6Трапка"), "трап"));
    }

    @Test
    public void completeFirstWord() {
        assertEquals(List.of("Алмазный меч", "Трапка", "Яйцо призыва аксолотля", "Яйцо призыва зомби", "Ёлка", "Diamond Sword").size(), c("").size());
        assertEquals(List.of("яйцо призыва аксолотля", "яйцо призыва зомби"), c("яй"));
        assertEquals(List.of("Яйцо призыва аксолотля", "Яйцо призыва зомби"), c("Яй"));
        assertEquals(List.of("тРапка"), c("тР")); // one, in the letters he writes
        assertEquals(List.of("елка"), c("ел"));
        assertEquals(List.of("diamond Sword"), c("diamond"));
    }

    @Test
    public void completeLaterWords() {
        assertEquals(List.of("призыва аксолотля", "призыва зомби"), c("яйцо", ""));
        assertEquals(List.of("аксолотля"), c("ЯЙЦО", "призыва", "ак"));
        assertEquals(List.of("аксолотля", "зомби"), c("яйцо", "призыва", ""));
        assertEquals(List.of("зомби"), c("яйцо", "призыва", "з"));
        assertEquals(List.of(), c("яйцо", "призыва", "зомби", ""));
        assertEquals(List.of(), c("меч", ""));
        assertEquals(List.of("меч"), c("алмазный", ""));
    }

    @Test
    public void nicks() {
        assertEquals(List.of("Steve", "stevie"), Words.starting(List.of("stevie", "Steve", "Alex", "STEVE"), "st"));
    }

    /** /ah search with a thing in the hand: its name is the search. A lot knows its own name, the translated and the English one. */
    @Test
    public void searchByTheNameOfTheThingInTheHand() {
        Set<String> renamed = Set.of("mine", "алмазный меч", "diamond sword");
        Set<String> plain = Set.of("алмазный меч", "diamond sword");
        Set<String> other = Set.of("железный меч", "iron sword");
        assertTrue(Words.matches(renamed, "Алмазный меч"));
        assertTrue(Words.matches(plain, "Алмазный меч"));
        assertFalse(Words.matches(other, "Алмазный меч"));
        assertTrue(Words.matches(renamed, "Mine"));
        assertFalse(Words.matches(plain, "Mine"));
        assertTrue(Words.matches(Set.of("штуковина"), "Штуковина"));
        assertTrue(Words.matches(Set.of("§6король арены", "name tag"), "Король арены"));
    }
}
