package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.hook.Hooks;
import me.tearsmilk.buyerfy.hook.Pebbles;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PebblesCatalogTest {

    private static Catalog catalog(String items) throws Exception {
        YamlConfiguration i = new YamlConfiguration();
        i.loadFromString(items);
        return new Catalog(new YamlConfiguration(), i, null, k -> null);
    }

    @Test
    public void thePebbleIsGoodsOfItsOwnAndPayCanBePebbles() throws Exception {
        Catalog c = catalog("items:\n"
                + "  PEBBLE: {item: 'systematic:pebble', price: 50, category: pebbles}\n"
                + "  DIAMOND: {price: 3, pay: pebbles}\n"
                + "  COAL: {price: 1, pay: money}\n"
                + "  IRON_INGOT: {price: 1, pay: pebbles, currency: rubies}\n"
                + "  GOLD_INGOT: {price: 1, pay: gold}\n");
        Map<String, Goods> by = c.goods.stream().collect(Collectors.toMap(g -> g.key, g -> g));
        assertEquals(Goods.Match.ID, by.get("PEBBLE").match);
        assertEquals("systematic:pebble", by.get("PEBBLE").item);
        assertEquals("", by.get("PEBBLE").currency);
        assertEquals("pebbles", by.get("DIAMOND").currency);
        assertEquals("", by.get("COAL").currency);
        assertEquals("currency wins", "rubies", by.get("IRON_INGOT").currency);
        assertEquals("", by.get("GOLD_INGOT").currency);
        assertEquals(1, c.problems.size());
        assertTrue(c.problems.get(0), c.problems.get(0).contains("pay is money or pebbles"));
        assertTrue(c.categories.containsKey("pebbles"));
    }

    @Test
    public void namesOfSystematic() {
        assertEquals("systematic:pebble", Pebbles.REF);
        assertTrue(Hooks.isCustomRef("Systematic:Pebble"));
    }
}
