package me.tearsmilk.startyfy.claims;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Scanner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ClaimBlocksTest {

    private static final String OLD_DEFAULTS = "enabled: true\n"
            + "# Блоки-приваты: поставил блок - земля вокруг защищена, сломал - защита снята.\n"
            + "private-blocks:\n"
            + "  # true = годится любой такой блок, а не только купленный или выданный.\n"
            + "  plain-blocks-too: false\n"
            + "  list:\n"
            + "    small: {item: \"COAL_BLOCK glow\", radius: 5, height: 10, price: 500}\n"
            + "    middle: {item: \"IRON_BLOCK glow\", radius: 10, height: 20, price: 2000}\n"
            + "    big: {item: \"DIAMOND_BLOCK glow\", radius: 20, height: 0, price: 10000}\n";

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    private static String bundled() {
        InputStream in = ClaimBlocksTest.class.getResourceAsStream("/modules/claims.yml");
        try (Scanner s = new Scanner(new InputStreamReader(in, StandardCharsets.UTF_8)).useDelimiter("\\A")) {
            return s.next();
        }
    }

    @Test
    public void oldDefaultsGetTheSixBlocksAndStopSelling() throws Exception {
        String next = TierUpgrade.apply(OLD_DEFAULTS);
        YamlConfiguration y = yaml(next);
        assertEquals(Arrays.asList("tiny", "little", "medium", "large", "protected", "unique", "small", "middle", "big").toString(),
                y.getConfigurationSection("private-blocks.list").getKeys(false).toString());
        assertEquals(0, y.getDouble("private-blocks.list.small.price"), 0);
        assertTrue(y.getBoolean("private-blocks.list.big.hidden"));
        assertEquals(5, y.getInt("private-blocks.list.small.radius"));
        assertEquals(31, y.getInt("private-blocks.list.protected.size"));
        assertEquals(4, y.getInt("private-blocks.list.unique.durability"));
        assertEquals(Arrays.asList("EMERALD_ORE", "DEEPSLATE_EMERALD_ORE"), y.getStringList("private-blocks.list.large.silk-touch"));
        assertEquals(Arrays.asList("III", "IBI", "III"), y.getStringList("private-blocks.list.tiny.recipe.shape"));
        assertEquals("IRON_INGOT", y.getString("private-blocks.list.tiny.recipe.keys.I"));
        assertTrue("comments stay", next.contains("# Блоки-приваты"));
        assertSame("once", next, TierUpgrade.apply(next));
    }

    @Test
    public void ownBlocksOfTheOwnerStay() throws Exception {
        String own = OLD_DEFAULTS.replace("price: 500}", "price: 750}") + "\nlimit:\n  count: 5\n";
        YamlConfiguration y = yaml(TierUpgrade.apply(own));
        assertEquals(750, y.getDouble("private-blocks.list.small.price"), 0);
        assertFalse(y.getBoolean("private-blocks.list.small.hidden"));
        assertEquals(5, y.getInt("limit.count"));
        assertEquals(21, y.getInt("private-blocks.list.large.size"));
    }

    @Test
    public void filesWithoutAListOrSection() throws Exception {
        assertEquals(7, yaml(TierUpgrade.apply("enabled: true\nprivate-blocks:\n  plain-blocks-too: true\nflags:\n  pvp: true\n")).getInt("private-blocks.list.little.size"));
        YamlConfiguration a = yaml(TierUpgrade.apply("enabled: true\nprivate-blocks:\n  plain-blocks-too: true\nflags:\n  pvp: true\n"));
        assertTrue(a.getBoolean("flags.pvp"));
        assertTrue(a.getBoolean("private-blocks.plain-blocks-too"));
        assertEquals(11, yaml(TierUpgrade.apply("enabled: true\n")).getInt("private-blocks.list.medium.size"));
        assertEquals(11, yaml(TierUpgrade.apply("private-blocks: {}\n")).getInt("private-blocks.list.medium.size"));
        assertEquals(11, yaml(TierUpgrade.apply("private-blocks:\n  list: {}\n")).getInt("private-blocks.list.medium.size"));
        assertEquals(11, yaml(TierUpgrade.apply("a: 1\r\nprivate-blocks:\r\n  list:\r\n    x: {item: STONE, radius: 1}\r\n")).getInt("private-blocks.list.medium.size"));
    }

    @Test
    public void theBundledFileHasTheSameBlocks() throws Exception {
        String b = bundled();
        assertTrue(b.contains(TierUpgrade.MARK));
        assertTrue(b.contains(TierUpgrade.TIERS));
        assertSame(b, TierUpgrade.apply(b));
        YamlConfiguration y = yaml(b);
        assertEquals(6, y.getConfigurationSection("private-blocks.list").getKeys(false).size());
    }

    @Test
    public void everyLineOfThePsHelpHasItsTexts() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            InputStream in = ClaimBlocksTest.class.getResourceAsStream("/lang/" + lang + "/claims.yml");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String w : PsCommand.HELP) {
                assertTrue(lang + " " + w, y.getString("claims.ps.help." + w + ".usage", "").startsWith(w));
                assertFalse(lang + " " + w, y.getStringList("claims.ps.help." + w + ".hover").isEmpty());
            }
            assertTrue(lang, y.getString("claims.ps.header").contains("────"));
            assertTrue(lang, y.getStringList("claims.info").toString().contains("{durability}"));
        }
    }

    @Test
    public void upgradesLastLongerWhenBoughtAgain() {
        java.util.Map<String, Long> none = java.util.Collections.emptyMap();
        java.util.Map<String, Long> one = ClaimBoosts.longer(none, "haste", 1000, 3600_000);
        assertEquals(Long.valueOf(3601_000), one.get("haste"));
        java.util.Map<String, Long> two = ClaimBoosts.longer(one, "haste", 2000, 3600_000);
        assertEquals("time stacks", Long.valueOf(7201_000), two.get("haste"));
        java.util.Map<String, Long> late = ClaimBoosts.longer(two, "haste", 9_000_000, 3600_000);
        assertEquals("over: from now", Long.valueOf(12_600_000), late.get("haste"));
        java.util.Map<String, Long> other = ClaimBoosts.longer(java.util.Collections.singletonMap("old", 5L), "wither", 10, 100);
        assertFalse("ended ones are dropped", other.containsKey("old"));
    }

    @Test
    public void strengthCountsFromTheLevelTheClaimHas() {
        java.util.TreeMap<Integer, Integer> table = new java.util.TreeMap<>();
        table.put(2, 9);
        table.put(3, 18);
        table.put(4, 27);
        table.put(5, 39);
        table.put(6, 54);
        assertEquals(9, ClaimStrength.price(table, 1, 2, 6));
        assertEquals(54, ClaimStrength.price(table, 1, 6, 6));
        assertEquals(21, ClaimStrength.price(table, 3, 5, 6));
        assertEquals(12, ClaimStrength.price(table, 4, 5, 6));
        assertEquals(-1, ClaimStrength.price(table, 3, 3, 6));
        assertEquals(-1, ClaimStrength.price(table, 3, 2, 6));
        assertEquals(-1, ClaimStrength.price(table, 1, 6, 5));
        assertEquals(-1, ClaimStrength.price(table, 1, 7, 9));
        java.util.TreeMap<Integer, Integer> unique = new java.util.TreeMap<>();
        unique.put(5, 12);
        unique.put(6, 27);
        unique.put(7, 45);
        unique.put(8, 66);
        unique.put(9, 90);
        assertEquals("from the base 4", 12, ClaimStrength.price(unique, 4, 5, 9));
        assertEquals(90, ClaimStrength.price(unique, 4, 9, 9));
        assertEquals(39, ClaimStrength.price(unique, 6, 8, 9));
    }

    @Test
    public void olderFilesGetTheShopSections() throws Exception {
        YamlConfiguration y = yaml(TierUpgrade.apply(OLD_DEFAULTS));
        assertEquals(9, y.getConfigurationSection("upgrades.list").getKeys(false).size());
        assertEquals(169, y.getInt("upgrades.list.invisibility.amethysts"));
        assertEquals(Arrays.asList("unique"), y.getStringList("upgrades.list.notice.tiers"));
        assertEquals(39, y.getInt("strength.costs.protected.5"));
        assertEquals(Arrays.asList("unique"), y.getStringList("repair.tiers"));
        assertEquals(12, y.getInt("strength.costs.unique.5"));
        assertEquals(90, y.getInt("strength.costs.unique.9"));
        assertEquals("ANCIENT_DEBRIS", y.getString("private-blocks.list.unique.item"));
        assertEquals("NETHERITE_BLOCK", y.getString("private-blocks.list.protected.item"));
        assertTrue(y.getBoolean("private-blocks.list.unique.hidden"));
        String once = TierUpgrade.apply(OLD_DEFAULTS);
        assertSame(once, TierUpgrade.apply(once));
    }

    /** The protected block of the first six-block version (durability 2), as the line upgrades leave it. */
    private static final String V2 = "enabled: true\n"
            + "private-blocks:\n"
            + "  tiers-version: 2\n"
            + "  plain-blocks-too: false\n"
            + "  list:\n"
            + "    protected:\n"
            + "      item: NETHERITE_BLOCK\n"
            + "      size: 31\n"
            + "      height: 0\n"
            + "      durability: 2\n"
            + "    unique:\n"
            + "      item: ANCIENT_DEBRIS\n"
            + "      size: 31\n"
            + "      durability: 2\n";

    @Test
    public void theProtectedBlockOfTheFirstVersionKeepsItsStrength() throws Exception {
        String next = TierUpgrade.apply(V2);
        YamlConfiguration y = yaml(next);
        assertEquals(1, y.getInt("private-blocks.list.protected.durability"));
        assertEquals(2, y.getInt("private-blocks.list.protected.former-durability"));
        assertEquals("only the protected one", 2, y.getInt("private-blocks.list.unique.durability"));
        assertFalse(y.contains("private-blocks.list.unique.former-durability"));
        assertTrue(TierUpgrade.lowered(V2, next));
        assertTrue(next.contains(TierUpgrade.MARK));
        assertSame("once", next, TierUpgrade.apply(next));
        assertFalse(TierUpgrade.lowered(next, TierUpgrade.apply(next)));
        assertFalse("new files are never lowered", TierUpgrade.lowered(OLD_DEFAULTS, TierUpgrade.apply(OLD_DEFAULTS)));
    }

    @Test
    public void moreExperienceAlsoForSmallDrops() {
        assertEquals(3, ClaimBoosts.more(3, 0.1, 0.5));
        assertEquals(4, ClaimBoosts.more(3, 0.1, 0.1));
        assertEquals(0, ClaimBoosts.more(0, 0.1, 0.0));
        java.util.Random r = new java.util.Random(7);
        long sum = 0;
        for (int i = 0; i < 100000; i++) {
            sum += ClaimBoosts.more(3, 0.1, r.nextDouble());
        }
        assertEquals("on average 10% more", 330000, sum, 3000);
    }
}
