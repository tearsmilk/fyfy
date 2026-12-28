package me.tearsmilk.systematic.trade;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DealTest {

    @Test
    public void bothHaveToBeReady() {
        Deal d = new Deal(5000);
        assertEquals(Deal.Click.READY, d.click(0, 10_000));
        assertEquals("one is not enough", 0, d.seconds(10_000));
        assertFalse(d.due(99_999));
        d.click(1, 11_000);
        assertEquals(5, d.seconds(11_000));
        assertEquals(5, d.seconds(11_999));
        assertEquals(1, d.seconds(15_999));
        assertFalse(d.due(15_999));
        assertTrue(d.due(16_000));
        assertEquals(Deal.Click.NOT_READY, d.click(0, 15_000));
        assertFalse("he has thought again", d.due(99_999));
        d.click(0, 16_000);
        assertEquals("from the beginning", 5, d.seconds(16_000));
    }

    @Test
    public void anyChangeStopsIt() {
        Deal d = new Deal(5000);
        assertFalse("nobody was ready", d.change(0, 1000));
        d.click(0, 10_000);
        d.click(1, 10_000);
        assertTrue(d.change(1, 14_999));
        assertFalse(d.ready(0) || d.ready(1) || d.due(99_999));
        assertEquals("his finger was on its way already", Deal.Click.TOO_SOON, d.click(0, 15_400));
        assertFalse(d.ready(0));
        assertEquals("who has changed it himself knows it", Deal.Click.READY, d.click(1, 15_400));
        assertEquals(Deal.Click.READY, d.click(0, 16_100));
        assertTrue(d.justChanged(1, 17_000) && !d.justChanged(1, 18_000) && !d.justChanged(0, 17_000));
        d.change(0, 17_000);
        assertFalse("also the own change", d.ready(1) || d.ready(0));
    }

    @Test
    public void aDoubleClickIsOne() {
        Deal d = new Deal(5000);
        d.click(0, 10_000);
        assertEquals(Deal.Click.READY, d.click(0, 10_120));
        assertTrue(d.ready(0));
        assertEquals("meant like that", Deal.Click.NOT_READY, d.click(0, 10_400));
    }

    @Test
    public void onlyTheDifferenceMoves() {
        Deal d = new Deal(0);
        assertTrue(d.coins(0, 700));
        assertFalse("the same sum is no change", d.coins(0, 700));
        d.coins(1, 200);
        assertEquals("-500 500", d.net(0, 0) + " " + d.net(1, 0));
        assertEquals("a tenth goes: 180 - 700, 630 - 200", "-520 430", d.net(0, 10) + " " + d.net(1, 10));
        d.coins(1, 690);
        assertEquals("with a tax both may pay", "-79 -60", d.net(0, 10) + " " + d.net(1, 10));
        d.coins(0, -5);
        assertEquals(0, d.coins(0));
        assertEquals(0, Deal.after(500, 100));
        assertEquals("nobody gets more than was given", 500, Deal.after(500, -20));
        assertEquals("rounded down", 95, Deal.after(101, 5));
    }

    @Test
    public void requests() {
        Requests r = new Requests();
        UUID a = new UUID(1, 1);
        UUID b = new UUID(2, 2);
        UUID c = new UUID(3, 3);
        assertEquals(0, r.wait(a, 1000, 5000));
        r.ask(a, c, 1000, 60_000);
        assertEquals(3000, r.wait(a, 3000, 5000));
        assertEquals(0, r.wait(b, 3000, 5000));
        r.ask(b, c, 3000, 60_000);
        assertEquals("the newest last", List.of(a, b), r.of(c, 5000));
        r.ask(a, c, 9000, 60_000);
        assertEquals(List.of(b, a), r.of(c, 9000));
        assertFalse("the other way round", r.take(a, c, 9000));
        assertTrue(r.take(c, a, 9000));
        assertFalse("once", r.take(c, a, 9000));
        assertFalse("too late", r.take(c, b, 63_000));
        r.ask(a, c, 70_000, 60_000);
        r.forget(a);
        assertEquals(List.of(), r.of(c, 70_000));
        assertEquals(0, r.wait(a, 70_000, 5000));
    }

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static Set<String> keys(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !(y.get(k) instanceof ConfigurationSection)).collect(Collectors.toSet());
    }

    private static List<String> words(YamlConfiguration y, String key) {
        return Pattern.compile("\\{[a-z-]+[}|]").matcher(String.valueOf(y.get(key))).results().map(m -> m.group()).sorted().toList();
    }

    @Test
    public void bothLanguagesSayTheSame() {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration en = yaml("messages_en_en.yml");
        assertEquals(keys(ru), keys(en));
        for (String k : keys(ru)) {
            if (k.startsWith("trade.") || k.startsWith("gui.trade.")) {
                assertEquals(k, words(ru, k), words(en, k));
                assertFalse(k, String.valueOf(en.get(k)).matches("(?s).*[а-яА-ЯёЁ].*"));
            }
        }
        for (String b : yaml("menus.yml").getConfigurationSection("trade").getKeys(false)) {
            assertTrue(b, ru.contains("gui.trade." + b + ".name"));
        }
    }
}
