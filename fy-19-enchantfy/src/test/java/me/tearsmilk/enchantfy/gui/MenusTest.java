package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.enchant.Chances;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Kind;
import me.tearsmilk.enchantfy.util.Colors;
import me.tearsmilk.enchantfy.util.Palette;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MenusTest {

    private static EnchantType type(String id, Kind kind, Integer... steps) {
        return new EnchantType(id, kind, List.of(steps), null, List.of(), Chances.DEFAULT, Map.of(), null);
    }

    private static List<EnchantType> defaults() {
        List<EnchantType> out = new ArrayList<>();
        for (String id : List.of("looting", "fortune", "efficiency", "sweeping_edge")) {
            out.add(type(id, Kind.VANILLA, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
        }
        out.add(type("drill", Kind.CUSTOM, 3, 5, 7));
        out.add(type("magnet", Kind.CUSTOM, 1, 2));
        out.add(type("autosmelt", Kind.CUSTOM, 1, 2));
        out.add(type("farmer", Kind.CUSTOM, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
        out.add(type("mending", Kind.MENDING, 1, 2, 4));
        return out;
    }

    @Test
    public void frame() {
        List<Integer> ring = Look.ring(54);
        assertEquals(26, ring.size());
        for (int c : new int[] {0, 8, 45, 53}) {
            assertTrue(ring.contains(c));
            assertTrue(Look.isCorner(c, 54));
        }
        assertFalse(Look.isCorner(4, 54));
        assertFalse(ring.contains(10));
        assertFalse(ring.contains(43));
        for (int s : AdminMenu.SLOTS) {
            assertFalse("a book under the frame: " + s, ring.contains(s));
        }
        for (int s : new int[] {AdminMenu.PREVIOUS, AdminMenu.NEXT, AdminMenu.INFO, InfoMenu.CLOSE, InfoMenu.ADMIN}) {
            assertTrue(ring.contains(s) && !Look.isCorner(s, 54)); // buttons sit on the bottom bar, corners stay red
        }
    }

    @Test
    public void centeredRows() {
        assertEquals(List.of(19, 20, 21, 22, 23, 24, 25, 30, 32), Look.centered(9, 2));
        assertEquals(List.of(22), Look.centered(1, 2));
        for (int n = 0; n <= 7; n++) {
            int[] c = Look.columns(n);
            assertEquals(n, c.length);
            for (int x : c) {
                assertTrue(x >= 1 && x <= 7);
            }
        }
        // the info menu: no enchantment on a button or on the frame
        Set<Integer> taken = new HashSet<>(List.of(InfoMenu.FUSION, InfoMenu.ABOUT, InfoMenu.MENDING, InfoMenu.RULES, InfoMenu.HELP));
        taken.addAll(Look.ring(54));
        for (int s : Look.centered(InfoMenu.MOST_ENCHANTS, InfoMenu.ENCHANT_ROW)) {
            assertFalse(String.valueOf(s), taken.contains(s));
        }
    }

    @Test
    public void everyBook() {
        List<EnchantType> all = defaults();
        assertEquals(60, AdminMenu.entries(all, AdminMenu.Category.ALL).size());
        assertEquals(40, AdminMenu.entries(all, AdminMenu.Category.VANILLA).size());
        assertEquals(17, AdminMenu.entries(all, AdminMenu.Category.CUSTOM).size());
        List<AdminMenu.Entry> m = AdminMenu.entries(all, AdminMenu.Category.MENDING);
        assertEquals(List.of(1, 2, 4), m.stream().map(AdminMenu.Entry::level).toList());
        assertEquals("looting", AdminMenu.entries(all, AdminMenu.Category.ALL).getFirst().type().id());
        assertEquals(3, AdminMenu.pages(60));
        assertEquals(1, AdminMenu.pages(0));
        assertEquals(1, AdminMenu.pages(28));
        assertEquals(2, AdminMenu.pages(29));
        assertEquals(2, AdminMenu.clampPage(9, 60));
        assertEquals(0, AdminMenu.clampPage(-1, 60));
    }

    @Test
    public void words() {
        Map<String, String> ru = Map.of("pickaxe", "кирки", "shovel", "лопаты", "any", "что угодно");
        assertEquals("кирки, лопаты", Menus.words(List.of("_PICKAXE", "_SHOVEL", "_pickaxe"), ru::get, ", "));
        assertEquals("что угодно", Menus.words(List.of("*"), ru::get, ", "));
        assertEquals("diamond sword", Menus.words(List.of("DIAMOND_SWORD"), ru::get, ", "));
        assertEquals(AdminMenu.Category.CUSTOM, Menus.category("Custom"));
        assertEquals(AdminMenu.Category.ALL, Menus.category("nope"));
    }

    /** The texts the menus ask for are there in both languages, and the lines of the items are not too wide. */
    @Test
    public void texts() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        Palette.load(null, config.getConfigurationSection("style.palette"), new ArrayList<>());
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages_" + lang + ".yml"));
            for (String key : List.of("gui.full", "gui.goes.game", "gui.info.title", "gui.info.chances", "gui.info.sure", "gui.info.enchant.description-line",
                    "gui.info.enchant.range", "gui.info.enchant.step", "gui.admin.title", "gui.admin.chosen", "gui.admin.other", "gui.admin.took", "gui.admin.full",
                    "gui.info.kinds.vanilla", "gui.info.kinds.custom", "gui.info.kinds.mending")) {
                assertTrue(lang + " " + key, y.isString(key));
            }
            for (String b : List.of("info.about", "info.fusion", "info.mending", "info.enchant", "info.rules", "info.help", "info.close", "info.admin",
                    "admin.previous", "admin.next", "admin.category", "admin.info")) {
                assertTrue(lang + " " + b, y.isString("gui." + b + ".name") && y.isList("gui." + b + ".lore"));
            }
            for (AdminMenu.Category c : AdminMenu.Category.values()) {
                assertTrue(y.isString("gui.admin.categories." + c.key()));
            }
            assertTrue(y.getString("gui.info.title").startsWith("{#window}"));
            assertTrue(y.getString("gui.admin.title").startsWith("{#window}"));
            for (String key : y.getConfigurationSection("gui").getKeys(true)) {
                if (!key.startsWith("info.help.chat") && y.isList("gui." + key)) {
                    for (String line : y.getStringList("gui." + key)) {
                        String plain = Colors.parse(Palette.apply(line.replaceAll("\\{[a-z-]+}", "00"))).replaceAll("\u00a7.", "");
                        assertTrue(lang + " gui." + key + " too wide: " + plain, plain.length() <= 38);
                    }
                }
            }
        }
    }
}
