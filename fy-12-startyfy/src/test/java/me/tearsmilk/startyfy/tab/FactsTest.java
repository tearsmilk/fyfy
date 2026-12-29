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

    @Test
    public void titles() {
        assertEquals("the words of the title", new LinkedHashSet<>(Arrays.asList("title", "title_after", "title_before")),
                Facts.used(Arrays.asList("{name}{title_after}", "\u0422\u0438\u0442\u0443\u043b: {title}", "{title_before}{name}", "{titles}")));
        me.tearsmilk.startyfy.hook.Placeholders words = new me.tearsmilk.startyfy.hook.Placeholders();
        assertEquals("no Systematic: empty", "", words.get(null, "title"));
        assertEquals("", words.get(null, "title_after"));
        assertEquals("", words.get(null, "title_before"));
        assertEquals("a word it does not know", null, words.get(null, "title_rarity"));
        assertEquals("\u00a7bL", me.tearsmilk.startyfy.hook.Titles.word("title", "\u00a7bL"));
        assertEquals(" \u00a7bL", me.tearsmilk.startyfy.hook.Titles.word("title_after", "\u00a7bL"));
        assertEquals("\u00a7bL ", me.tearsmilk.startyfy.hook.Titles.word("title_before", "\u00a7bL"));
        assertEquals("no space without a title", "", me.tearsmilk.startyfy.hook.Titles.word("title_after", ""));
        assertEquals("", me.tearsmilk.startyfy.hook.Titles.word("title_before", null));
        assertEquals(null, me.tearsmilk.startyfy.hook.Titles.word("title_id", "x"));
    }

    @Test
    public void boardLinesWithoutTitle() {
        java.util.List<String> lines = Arrays.asList("", "&7Nick: {name}", "{#9B0D23}\u2503 &fTitle: {title}", "&7Clan: {clan_name}", "{name}{title_after}", "&7Ping: {ping}");
        java.util.List<String> hide = java.util.Collections.singletonList("title"); // the default of tab.yml
        String[] none = {"name", "Bob", "title", "", "title_after", "", "title_before", "", "clan_name", "", "ping", "3"};
        assertEquals("{title_after} after a name keeps its line", Arrays.asList("", "&7Nick: {name}", "&7Clan: {clan_name}", "{name}{title_after}", "&7Ping: {ping}"), TabModule.shown(lines, hide, none));
        String[] some = {"name", "Bob", "title", "\u00a7x\u00a73\u00a7F\u00a7D\u00a78\u00a7F\u00a70Loli", "title_after", " Loli", "title_before", "Loli ", "clan_name", "", "ping", "3"};
        assertEquals("with a title every line stays", lines, TabModule.shown(lines, hide, some));
        assertEquals("other words on request", Arrays.asList("", "&7Nick: {name}", "&7Ping: {ping}"), TabModule.shown(lines, Arrays.asList("title", "title_after", "clan_name"), none));
        org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new File("src/main/resources/modules/tab.yml"));
        assertEquals("the file", hide, y.getStringList("board.hide-if-empty"));
        assertEquals("nothing to hide", lines, TabModule.shown(lines, java.util.Collections.<String>emptyList(), none));
        assertEquals("a word that is not worked out does not hide", Arrays.asList("{rubies}"), TabModule.shown(Arrays.asList("{rubies}"), Arrays.asList("rubies"), none));
        assertTrue("only colours", TabModule.blank("\u00a7r\u00a77 "));
        assertTrue(TabModule.blank(""));
        assertFalse(TabModule.blank("\u00a7bL"));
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
