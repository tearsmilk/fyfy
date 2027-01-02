package me.tearsmilk.systematic.combat;

import me.tearsmilk.systematic.util.Messages;
import me.tearsmilk.systematic.util.Upgrade;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CombatTextsTest {

    private static String res(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private static String plain(String raw, String... values) {
        return Messages.plurals(raw, values).replaceAll("&#[0-9A-Fa-f]{6}|\\{#[a-z-]+}|<[^>]+>", "");
    }

    @Test
    public void theSnowballLore() throws Exception {
        YamlConfiguration m = new YamlConfiguration();
        m.loadFromString(res("items/messages.yml"));
        List<String> lore = m.getStringList("items.komsnega.lore");
        String[] v = {"radius", "5", "cooldown", "20"};
        List<String> out = new ArrayList<>();
        for (String l : lore) {
            out.add(plain(l, v).replace("{radius}", "5").replace("{cooldown}", "20"));
        }
        assertEquals(List.of("", "Особенности:", "▪ накладывает замедление в радиусе 5 блоков", "▪ наносит урон сквозь броню",
                "▪ продлевает режим PvP", "▪ перезарядка 20 секунд"), out);
        assertEquals("1 блока", Messages.plurals("{radius} {radius|блока|блоков|блоков}", "radius", "1").replace("{radius}", "1"));
        YamlConfiguration c = new YamlConfiguration();
        c.loadFromString(res("items/config.yml"));
        assertEquals(20, c.getInt("items.komsnega.cooldown"));
        assertEquals(List.of("GOLDEN_APPLE", "SNOWBALL"), c.getStringList("items.komsnega.recipe.ingredients"));
        assertEquals(1, c.getInt("file-version"));
    }

    @Test
    public void trapLoreOfVersionThree() throws Exception {
        YamlConfiguration m = new YamlConfiguration();
        m.loadFromString(res("traps/messages.yml"));
        String[] v = {"duration", "15", "cooldown", "60"};
        List<String> two = new ArrayList<>();
        for (String l : m.getStringList("types.trap2.lore")) {
            two.add(plain(l, v).replace("{width}", "7").replace("{length}", "7").replace("{duration}", "15").replace("{cooldown}", "60"));
        }
        assertEquals(List.of("", "Особенности:", "▪ создаёт коробку 7x7 в месте активации", "▪ держится 15 секунд",
                "▪ внутри нельзя ставить и ломать блоки", "▪ можно ливнуть с помощью Ливалки", "▪ перезарядка 60 секунд"), two);
        assertTrue(m.getStringList("types.trap1.lore").stream().noneMatch(l -> l.contains("ливнуть")));
    }

    /** The new default lore replaces the old default one; lore he wrote himself stays. */
    @Test
    public void upgradeKeepsHisOwnLore() throws Exception {
        String before = res("old/2/traps/messages.yml");
        String now = res("traps/messages.yml");
        String own = before.replace("name: \"<gradient:#FFE082:#FFB300>Трапка II</gradient>\"", "name: \"Моя вторая\"");
        int at = own.indexOf("  trap1:");
        int lore = own.indexOf("    lore:", at);
        own = own.substring(0, lore) + "    lore:\n      - \"моя строка\"\n" + own.substring(own.indexOf("  trap2:"));
        List<String> lost = new ArrayList<>();
        String next = Upgrade.merge(own, before, now, false, lost);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(next);
        assertEquals(List.of("моя строка"), y.getStringList("types.trap1.lore"));
        assertEquals("Моя вторая", y.getString("types.trap2.name"));
        assertEquals("the default lore of trap2 is the new one", "&#8C8C8CОсобенности:", y.getStringList("types.trap2.lore").get(1));
        assertEquals(3, y.getInt("texts-version"));
        assertTrue(lost.toString(), lost.isEmpty());
    }
}
