package me.tearsmilk.auctionfy.gui;

import me.tearsmilk.auctionfy.core.Lot;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;

public class SortTest {

    private static Lot lot(long id, long price) {
        return new Lot(id, false, "", false, UUID.randomUUID(), "x", new byte[0], 1, false, price, 0, List.of(), 0, Long.MAX_VALUE, 0);
    }

    @Test
    public void theCheapestComesFirst() {
        assertEquals(Browser.Sort.CHEAP, Browser.FIRST);
        List<Lot> sorted = List.of(lot(1, 500), lot(2, 20), lot(3, 900), lot(4, 20)).stream().sorted(Browser.FIRST.order).toList();
        assertEquals(List.of(4L, 2L, 1L, 3L), sorted.stream().map(Lot::id).toList()); // equal prices: the newer first
    }

    @Test
    public void aFreshOpeningForgetsCategorySortAndPage() {
        Browser.View v = new Browser.View();
        assertEquals(-1, v.category);
        assertEquals(Browser.Sort.CHEAP, v.sort);
        v.category = 5;
        v.sort = Browser.Sort.DEAR;
        v.page = 3;
        v.bids = true;
        java.util.function.Predicate<Lot> only = l -> l.id() == 1;
        v.restart(only);
        assertEquals(-1, v.category);
        assertEquals(Browser.Sort.CHEAP, v.sort);
        assertEquals(0, v.page);
        assertEquals(only, v.filter);
        assertEquals(true, v.bids); // the mode he chose stays
        v.restart(null);
        assertEquals(null, v.filter);
    }
}
