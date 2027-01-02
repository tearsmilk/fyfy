package me.tearsmilk.chestfy.chest;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SearchTest {

    /** Needs no server as long as the id or the dictionary decides. */
    private static boolean finds(String text, Material type) {
        YamlConfiguration texts = YamlConfiguration.loadConfiguration(new InputStreamReader(
                SearchTest.class.getResourceAsStream("/messages_ru_ru.yml"), StandardCharsets.UTF_8));
        Predicate<ItemStack> search = ItemNames.search(text, texts.getConfigurationSection("search-words"));
        return search.test(new ItemStack(type) {
            @Override
            public boolean hasItemMeta() {
                return false;
            }
        });
    }

    @Test
    public void russianWords() {
        assertTrue(finds("алмазный меч", Material.DIAMOND_SWORD));
        assertTrue(finds("меч", Material.IRON_SWORD));
        assertTrue(finds("  АЛМ ", Material.DIAMOND));
        assertTrue(finds("железная кирка", Material.IRON_PICKAXE));
        assertTrue(finds("эндер жемчуг", Material.ENDER_PEARL));
        assertTrue(finds("берёзовые доски", Material.BIRCH_PLANKS));
        assertTrue(finds("руда", Material.GOLD_ORE));
        assertTrue(finds("зелёная шерсть", Material.GREEN_WOOL));
        assertTrue(finds("кость", Material.BONE));
        assertFalse(finds("алмазный меч", Material.DIAMOND_PICKAXE));
        assertFalse(finds("меч", Material.DIAMOND));
        assertFalse(finds("топор", Material.IRON_PICKAXE));
    }

    @Test
    public void englishIds() {
        assertTrue(finds("diamond_sw", Material.DIAMOND_SWORD));
        assertTrue(finds("sword iron", Material.IRON_SWORD));
        assertFalse(finds("sword gold", Material.IRON_SWORD));
    }

    @Test
    public void typedTextIsHarmless() {
        assertEquals("vault_eco_balance", Organizer.clean("%vault_eco_balance%"));
        assertEquals("cглифglyph:x", Organizer.clean("&cглиф{glyph:x}"));
        assertEquals(24, Organizer.clean("012345678901234567890123456789").length());
    }

    @Test
    public void wildcards() {
        assertTrue(ItemRules.wildcard("*_spawn_egg").matcher("PIG_SPAWN_EGG").matches());
        assertTrue(ItemRules.wildcard("event_*").matcher("event_1").matches());
        assertFalse(ItemRules.wildcard("world").matcher("world_nether").matches());
        assertFalse(ItemRules.wildcard("a.c").matcher("abc").matches());
        assertTrue(ItemRules.wildcard("*").matcher("anything").matches());
    }
}
