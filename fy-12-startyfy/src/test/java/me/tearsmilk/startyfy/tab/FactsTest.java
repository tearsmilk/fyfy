package me.tearsmilk.startyfy.tab;

import me.tearsmilk.startyfy.util.Numbers;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FactsTest {

    @Test
    public void numbers() {
        assertEquals("412,626", Numbers.of(412626, ","));
        assertEquals("1 412 626", Numbers.of(1412626, " "));
        assertEquals("412626", Numbers.of(412626, ""));
        assertEquals("0", Numbers.of(0, ","));
        assertEquals("a separator that means something elsewhere", "1$000", Numbers.of(1000, "$"));
    }

    @Test
    public void playtime() {
        String[] u = {"\u0434.", "\u0447.", "\u043c\u0438\u043d."};
        assertEquals("29\u0434. 4\u0447.", Numbers.played(29 * 86400 + 4 * 3600 + 59 * 60, u));
        assertEquals("4\u0447. 12\u043c\u0438\u043d.", Numbers.played(4 * 3600 + 12 * 60 + 30, u));
        assertEquals("29\u0434.", Numbers.played(29 * 86400 + 5 * 60, u));
        assertEquals("0\u043c\u0438\u043d.", Numbers.played(59, u));
    }

    @Test
    public void onlyWhatIsUsed() {
        assertEquals(new LinkedHashSet<>(Arrays.asList("kills", "x")), Facts.used(Arrays.asList("a {kills}", null, "{x} {name}", "deaths")));
        assertEquals(new LinkedHashSet<>(Arrays.asList("rubies", "top_balance_1_name", "rank_kills")), Facts.used(Arrays.asList("{rubies} {top_balance_1_name}", "{rank_kills}{topping}")));
        assertEquals("the words of ClanFy", new LinkedHashSet<>(Arrays.asList("clan_tag", "clan_level", "clan_treasury")), Facts.used(Arrays.asList("{clan_tag}{name}", "{clan_level} {clan_treasury}", "{clan}")));
        me.tearsmilk.startyfy.hook.Placeholders words = new me.tearsmilk.startyfy.hook.Placeholders();
        assertEquals("no ClanFy: empty", "", words.get(null, "clan_tag"));
        assertEquals("a word ClanFy does not offer here", null, words.get(null, "clan_role"));
        assertEquals(new LinkedHashSet<>(Arrays.asList("credits")), Facts.used(Arrays.asList("К: {credits}")));
        assertEquals("no Systematic: 0", "0", words.get(null, "credits"));
        assertTrue(Facts.used(Arrays.asList("{ping}")).isEmpty());
    }

    /** What a file of an older version does not have comes from here. */
    @Test
    public void theFile() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new File("src/main/resources/modules/tab.yml"));
        for (String key : new String[] {"no-group.title", "no-group.prefix", "no-group.suffix", "number-separator", "date-format", "time-format"}) {
            assertTrue(key, y.isString(key));
        }
        assertFalse(y.getMapList("groups").size() > 0);
        java.time.format.DateTimeFormatter.ofPattern(y.getString("date-format") + y.getString("time-format"));
    }

    @Test
    public void listOrderByYumiWeightThenSettings() {
        java.util.List<String> yumi = Arrays.asList("hype", "succub", "demon", "wizard", "crystal", "holly", "aura", "default");
        java.util.List<String> order = Arrays.asList("owner", "admin", "default");
        assertEquals(0, TabModule.place(yumi, order, "hype"));
        assertEquals(4, TabModule.place(yumi, order, "Crystal"));
        assertEquals(7, TabModule.place(yumi, order, "default"));
        assertEquals("not a group of Yumi: the settings", 1, TabModule.place(yumi, order, "admin"));
        assertEquals(1, TabModule.place(null, order, "admin"));
        assertEquals(99, TabModule.place(null, order, "hype"));
        assertEquals(99, TabModule.place(yumi, order, null));
        assertTrue(TabModule.place(yumi, order, "hype") < TabModule.place(yumi, order, "crystal"));
    }
}
