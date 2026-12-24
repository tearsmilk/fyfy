package me.tearsmilk.buyerfy.gui;

import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.sell.Catalog;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;

/** Which categories the main page shows. */
public class CategoriesTest {

    private static String shown(String items, String config) throws Exception {
        YamlConfiguration i = new YamlConfiguration();
        i.loadFromString(items);
        YamlConfiguration c = new YamlConfiguration();
        c.loadFromString(config);
        Catalog catalog = new Catalog(c, i, null, k -> null);
        Market market = new Market(line -> { }, new Random(2));
        market.configure(catalog.rules, catalog.goods, null, 1_800_000_000_000L);
        List<Market.Offer> offers = market.offers(false, new UUID(0, 5), false, 1_800_000_000_000L);
        return Menus.filled(catalog, offers).stream().map(x -> x.id).collect(Collectors.joining(","));
    }

    @Test
    public void onlyThoseWithGoods() throws Exception {
        assertEquals("the order of the file; empty ones are hidden; own ones and goods without one are there", "wood,ores,gems,other", shown(
                "categories: {wood: {icon: OAK_LOG}, empty: {icon: STONE}, ores: {icon: COAL}}\n"
                        + "items:\n  COAL: {price: 1, category: ores}\n  DIAMOND: {price: 5, category: gems}\n  OAK_LOG: {price: 1, category: wood}\n  DIRT: 1\n", "a: 1"));
    }

    @Test
    public void aCategoryWithNothingInThisRotationIsHiddenToo() throws Exception {
        assertEquals("ores", shown("items:\n  COAL: {price: 1, category: ores, always: true}\n  DIAMOND: {price: 5, category: gems}\n", "rotation: {items: 1}"));
    }
}
