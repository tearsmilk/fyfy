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
import static org.junit.Assert.assertNull;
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
        assertEquals("the three old blocks are gone", Arrays.asList("tiny", "little", "medium", "large", "protected", "unique").toString(),
                y.getConfigurationSection("private-blocks.list").getKeys(false).toString());
        assertEquals(Arrays.asList("small", "middle", "big"), TierUpgrade.oldKinds(OLD_DEFAULTS));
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
        String own = OLD_DEFAULTS.replace("price: 500}", "price: 750}").replace("  list:\n", "  list:\n    mine: {item: STONE, radius: 3}\n") + "\nlimit:\n  count: 5\n";
        YamlConfiguration y = yaml(TierUpgrade.apply(own));
        assertFalse("an old key goes even when edited", y.contains("private-blocks.list.small"));
        assertEquals("his own block stays", 3, y.getInt("private-blocks.list.mine.radius"));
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
        assertTrue(b.contains(TierUpgrade.HOLOGRAM));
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
        assertEquals("#20000000", y.getString("hologram.background"));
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

    private static Claim block(String name, int x, int z, int r, String kind, java.util.UUID owner) {
        Claim c = new Claim(name, "world", new me.tearsmilk.startyfy.axe.Box(x - r, -64, z - r, x + r, 319, z + r), 1, new int[] {x, 0, z});
        c.kind = kind;
        c.owner(owner, true);
        return c;
    }

    @Test
    public void squaresSideBySide() {
        me.tearsmilk.startyfy.axe.Box a = new me.tearsmilk.startyfy.axe.Box(0, 0, 0, 4, 10, 4);
        assertTrue(ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(5, 0, 0, 9, 10, 4)));
        assertTrue("a shared border of one block is enough", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(5, 0, 4, 9, 10, 8)));
        assertFalse("corners only", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(5, 0, 5, 9, 10, 9)));
        assertFalse("a gap", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(6, 0, 0, 10, 10, 4)));
        assertFalse("overlapping", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(4, 0, 0, 8, 10, 4)));
        assertFalse("side by side but at another height", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(5, 11, 0, 9, 20, 4)));
        assertTrue("one on top of the other", ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(0, 11, 0, 4, 20, 4)));
        assertTrue(ClaimsModule.beside(a, new me.tearsmilk.startyfy.axe.Box(0, 0, -5, 4, 10, -1)));
    }

    @Test
    public void mergeFindsTheChainOfTheSameTierAndOwner() {
        java.util.UUID me = new java.util.UUID(1, 1);
        java.util.UUID other = new java.util.UUID(2, 2);
        ClaimIndex index = new ClaimIndex();
        Claim a = block("a", 0, 0, 2, "tiny", me);
        Claim b = block("b", 5, 0, 2, "tiny", me);
        Claim c = block("c", 10, 0, 2, "tiny", me);
        Claim far = block("far", 16, 0, 2, "tiny", me);
        Claim kind = block("kind", 0, 5, 2, "little", me);
        Claim theirs = block("theirs", -5, 0, 2, "tiny", other);
        for (Claim x : new Claim[] {a, b, c, far, kind, theirs}) {
            index.add(x);
        }
        java.util.List<Claim> found = ClaimsModule.mergeable(index, a, me);
        assertEquals("b and c through b; not the far one, another tier or another owner", Arrays.asList(b, c), found);
        c.group = "g";
        far.group = "g";
        assertEquals("a group comes along whole", Arrays.asList(b, c, far), ClaimsModule.mergeable(index, a, me));
        assertTrue(ClaimsModule.mergeable(index, theirs, other).isEmpty());
        assertTrue(ClaimsModule.sameGroup(c, far));
        assertFalse(ClaimsModule.sameGroup(a, b));
    }

    @Test
    public void aGroupSharesPeopleRulesAndUpgrades() {
        java.util.UUID me = new java.util.UUID(1, 1);
        java.util.UUID friend = new java.util.UUID(3, 3);
        Claim a = block("a", 0, 0, 2, "tiny", me);
        Claim b = block("b", 5, 0, 2, "tiny", me);
        b.member(friend, true);
        b.home = new double[] {1, 2, 3, 0, 0};
        a.join(b);
        assertTrue(a.members().contains(friend));
        assertEquals(1, a.home[0], 0);
        a.boosts = java.util.Collections.singletonMap("haste", 500L);
        b.share(a);
        assertEquals(a.boosts, b.boosts);
        assertEquals(a.members(), b.members());
    }

    @Test
    public void namesOfTheExplosionsOnEveryVersion() {
        assertEquals("tnt", PrivateBlocks.source("TNT"));
        assertEquals("tnt", PrivateBlocks.source("PRIMED_TNT"));
        assertEquals("tnt_minecart", PrivateBlocks.source("MINECART_TNT"));
        assertEquals("tnt_minecart", PrivateBlocks.source("TNT_MINECART"));
        assertEquals("creeper", PrivateBlocks.source("CREEPER"));
    }

    @Test
    public void claimBlocksNeverOverlapButMayTouch() {
        java.util.UUID me = new java.util.UUID(1, 1);
        ClaimIndex index = new ClaimIndex();
        Claim a = block("a", 100, 0, 2, "tiny", me);
        index.add(a);
        me.tearsmilk.startyfy.axe.Box four = new me.tearsmilk.startyfy.axe.Box(102, -64, -2, 106, 319, 2);
        assertSame("his own claim is in the way too", a, Overlap.inside(index, "world", four, null));
        assertEquals("one block further and they touch", 1, Overlap.away(four, a.box));
        me.tearsmilk.startyfy.axe.Box five = new me.tearsmilk.startyfy.axe.Box(103, -64, -2, 107, 319, 2);
        assertNull("side by side is fine", Overlap.inside(index, "world", five, null));
        me.tearsmilk.startyfy.axe.Box on = new me.tearsmilk.startyfy.axe.Box(98, -64, -2, 102, 319, 2);
        assertEquals(5, Overlap.away(on, a.box));
        assertNull("itself is never in the way", Overlap.inside(index, "world", a.box, a));
    }

    /** A file of version 3: the six blocks from the bottom of the world to the sky. */
    @Test
    public void claimBlocksBecomeCubes() throws Exception {
        String v3 = "private-blocks:\n  tiers-version: 3\n  list:\n    tiny:\n      item: IRON_BLOCK\n      size: 5\n      height: 0\n"
                + "    unique:\n      item: ANCIENT_DEBRIS\n      size: 31\n      height: 0\n    mine:\n      item: STONE\n      size: 3\n      height: 0\n"
                + "    large:\n      item: EMERALD_ORE\n      size: 21\n      height: 4\n";
        YamlConfiguration y = yaml(TierUpgrade.apply(v3));
        assertEquals(2, y.getInt("private-blocks.list.tiny.height"));
        assertEquals(15, y.getInt("private-blocks.list.unique.height"));
        assertEquals("his own block keeps its height", 0, y.getInt("private-blocks.list.mine.height"));
        assertEquals("a height he set stays", 4, y.getInt("private-blocks.list.large.height"));
        assertTrue(TierUpgrade.apply(v3).contains(TierUpgrade.MARK));
        YamlConfiguration v2 = yaml(TierUpgrade.apply(V2));
        assertEquals("a file of version 2 goes through both steps", 15, v2.getInt("private-blocks.list.protected.height"));
        assertEquals(1, v2.getInt("private-blocks.list.protected.durability"));
    }
}
