package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.offers.OfferRules.Good;
import me.tearsmilk.buyerfy.till.SaleBook;
import me.tearsmilk.buyerfy.till.SaleBook.Sale;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class OffersTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final long HOUR = 3_600_000L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final List<String> said = new ArrayList<>();

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static OfferRules jar() {
        List<String> problems = new ArrayList<>();
        OfferRules r = OfferRules.read(yaml("offers.yml"), k -> true, problems);
        assertEquals("[]", problems.toString());
        return r;
    }

    private static UUID player(int i) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:P" + i).getBytes(StandardCharsets.UTF_8));
    }

    private static String text(List<Good> goods) {
        return goods.stream().map(g -> g.key + g.price).collect(Collectors.joining(" "));
    }

    private File file() {
        return new File(tmp.getRoot(), "offers.log");
    }

    private SaleBook book() throws IOException {
        return new SaleBook(file(), said::add);
    }

    // ---------------------------------------------------------------- goods and prices

    @Test
    public void everybodyHasHisOwnAndAsMuchOfEveryKind() {
        OfferRules r = jar();
        Set<String> all = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            List<Good> goods = r.goods(player(i), 9, 0);
            assertEquals(14, goods.size());
            assertEquals("no item twice", 14, goods.stream().map(g -> g.key).distinct().count());
            assertEquals("7 4 1 2", r.tiers.values().stream().map(t -> String.valueOf(goods.stream().filter(g -> g.tier == t).count())).collect(Collectors.joining(" ")));
            assertEquals("the menu, a restart", text(goods), text(jar().goods(player(i), 9, 0)));
            all.add(text(goods));
            for (Good g : goods) {
                double base = g.tier.items.stream().filter(x -> x.key.equals(g.key)).findFirst().get().base;
                assertTrue(g.key + " " + g.price, Math.abs(g.price - base) <= base * 0.15 + 1e-6 && g.price >= g.tier.min && g.price <= g.tier.max);
            }
        }
        assertEquals("nobody has the same", 500, all.size());
        assertNotEquals("the next round", text(r.goods(player(1), 9, 0)), text(r.goods(player(1), 10, 0)));
        long emerald = 0;
        for (int i = 0; i < 4000; i++) {
            emerald += r.goods(player(i), 3, 0).stream().filter(g -> g.key.equals("EMERALD")).count();
        }
        assertEquals("everything has the same chance: 7 of 16", 1750, emerald, 120);
    }

    @Test
    public void morePlacesMoveNothing() {
        OfferRules r = jar();
        for (int i = 0; i < 100; i++) {
            List<Good> usual = r.goods(player(i), 2, 0);
            List<Good> more = r.goods(player(i), 2, 3);
            assertEquals(17, more.stream().map(g -> g.key).distinct().count());
            assertEquals(text(usual), text(more.subList(0, 14)));
            assertEquals("common", more.get(16).tier.id);
            assertEquals("never more than there is", 23, r.goods(player(i), 2, 99).size());
        }
    }

    @Test
    public void sums() {
        assertEquals(189, OfferRules.sum(189.3125, 1, 1), 0);
        assertEquals("not 32 times 189", 6058, OfferRules.sum(189.3125, 32, 1), 0);
        assertEquals(284, OfferRules.sum(189.3125, 1, 1.5), 0);
        assertEquals("never for nothing", 1, OfferRules.sum(0.1, 1, 1), 0);
    }

    @Test
    public void mistakesInTheFile() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("hours: often\nspread: 200\ntiers:\n  a: {color: red, price: 1-9, goods: {COAL: 5, STONE: 10, DIRT: x, GONE: 5, 'a.b': 5}}\n  b: {price: x, goods: {COAL: 5, SAND: 5}}\n  C: {}\n  d: 5\n");
        List<String> problems = new ArrayList<>();
        OfferRules r = OfferRules.read(y, k -> !k.equals("GONE"), problems);
        assertEquals(12 * HOUR, r.period);
        assertEquals(15, r.spread, 0);
        assertEquals("[COAL]", r.tiers.get("a").items.stream().map(i -> i.key).collect(Collectors.toList()).toString());
        assertEquals("[SAND]", r.tiers.get("b").items.stream().map(i -> i.key).collect(Collectors.toList()).toString());
        assertEquals(problems.toString(), 11, problems.size());
        assertEquals("fewer than wanted", 2, r.goods(A, 1, 0).size());
        assertEquals("nothing at all", 0, OfferRules.read(new YamlConfiguration(), k -> true, problems).goods(A, 1, 0).size());
    }

    @Test
    public void bothLanguagesHaveEveryName() {
        YamlConfiguration ru = yaml("offers_ru_ru.yml");
        YamlConfiguration en = yaml("offers_en_en.yml");
        assertEquals(keys(ru), keys(en));
        for (String k : keys(ru)) {
            assertEquals(k, words(ru, k), words(en, k));
            assertFalse(k, String.valueOf(en.get(k)).matches("(?s).*[а-яА-ЯёЁ].*"));
            assertFalse("colours only from the palette: " + k, (String.valueOf(ru.get(k)) + en.get(k)).matches("(?s).*&[0-9a-f#].*"));
        }
        for (OfferRules.Tier t : jar().tiers.values()) {
            assertTrue(t.id, ru.contains("tiers." + t.id));
            t.items.forEach(i -> assertTrue(i.key, ru.contains("items." + i.key)));
            assertTrue("enough for a choice: " + t.id, t.items.size() >= 2 * t.count);
        }
        assertEquals("places for all", 14, yaml("offers.yml").getIntegerList("menu.goods").size());
    }

    private static Set<String> keys(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !(y.get(k) instanceof ConfigurationSection)).collect(Collectors.toSet());
    }

    private static List<String> words(YamlConfiguration y, String key) {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{[a-z]+}").matcher(String.valueOf(y.get(key)));
        while (m.find()) {
            out.add(m.group());
        }
        Collections.sort(out);
        return out;
    }

    // ---------------------------------------------------------------- the round

    @Test
    public void rounds() throws IOException {
        SaleBook b = book();
        assertTrue(b.tick(12 * HOUR, 1000, false));
        assertEquals(1, b.round().id);
        assertEquals(1000 + 12 * HOUR, b.round().end);
        assertFalse(b.tick(12 * HOUR, 999 + 12 * HOUR, false));
        b.close(true);
        b = book();
        assertEquals("a restart", 1, b.round().id);
        assertFalse(b.tick(12 * HOUR, 999 + 12 * HOUR, false));
        assertTrue(b.tick(12 * HOUR, 1000 + 30 * HOUR, false));
        assertEquals("the hours of the day stay", 1000 + 24 * HOUR, b.round().start);
        assertEquals(2, b.round().id);
        assertTrue("an admin", b.tick(12 * HOUR, 5000 + 30 * HOUR, true));
        assertEquals(5000 + 42 * HOUR, b.round().end);
    }

    @Test
    public void limits() throws IOException {
        SaleBook b = book();
        b.tick(HOUR, 1000, false);
        b.paid(b.sold(A, "Ann", "x", 10, 0, 1, "EMERALD", 60, 2000));
        assertEquals(4, b.left(A, "EMERALD", 64));
        assertEquals("others and other goods", 64, b.left(B, "EMERALD", 64));
        assertEquals(64, b.left(A, "COAL", 64));
        b.refused(b.sold(A, "Ann", "x", 10, 0, 1, "EMERALD", 4, 2000));
        assertEquals("nothing was sold", 4, b.left(A, "EMERALD", 64));
        assertEquals("the owner has lowered it", 0, b.left(A, "EMERALD", 10));
        b.close(true);
        b = book();
        assertEquals("a restart", 4, b.left(A, "EMERALD", 64));
        Sale late = b.sold(A, "Ann", "x", 10, 0, 1, "EMERALD", 2, 2000);
        b.tick(HOUR, 1000 + HOUR, false);
        assertEquals("a new round", 64, b.left(A, "EMERALD", 64));
        b.refused(late);
        assertEquals("what belongs to the old one does not count", 64, b.left(A, "EMERALD", 64));
        try {
            b.sold(A, "Ann", "x", 10, 0, 1, "EMERALD", 2, 2000);
            throw new AssertionError("the old round");
        } catch (IOException e) {
            assertEquals(0, b.open().size());
        }
    }

    // ---------------------------------------------------------------- a crash

    @Test
    public void theServerDiesInASale() throws IOException {
        SaleBook b = book();
        b.tick(HOUR, 1000, false);
        b.paid(b.sold(A, "Ann", "vault", 10, 5, 1, "EMERALD", 3, 2000));
        b.sold(A, "Ann", "vault", 20, 15, 1, "EMERALD", 6, 2000);
        b = book(); // no close: it has died
        assertEquals(1, b.open().size());
        Sale s = b.open().get(0);
        assertEquals("20.0 15.0 6 Ann vault", s.sum + " " + s.before + " " + s.amount + " " + s.name + " " + s.economy);
        assertTrue(b.open(A));
        assertEquals("the limit counts once", 55, b.left(A, "EMERALD", 64));
        assertEquals("both may be missing in his inventory", 2, b.doubtful(A, 0).size());
        assertEquals("he knows the first", 1, b.doubtful(A, 2000).size());
        assertEquals("no two have the same number", 2001, s.time);
        s = b.again(s, 7);
        b = book(); // and dies again
        assertEquals("compared with the new balance", 7, b.open().get(0).before, 0);
        assertEquals("the limit counts still once", 55, b.left(A, "EMERALD", 64));
        assertEquals(2, b.doubtful(A, 0).size());
        b.paid(b.open().get(0));
        b.known(A);
        assertEquals(0, b.doubtful(A, 0).size());
        b.close(true);
        b = book();
        assertEquals(0, b.open().size());
        assertFalse(b.asked(A));
        assertEquals(55, b.left(A, "EMERALD", 64));
        assertEquals("[]", said.toString());
    }

    @Test
    public void aProperStopAsksNobody() throws IOException {
        SaleBook b = book();
        b.tick(HOUR, 1000, false);
        b.paid(b.sold(A, "Ann", "x", 10, 5, 1, "EMERALD", 3, 2000));
        assertEquals("[" + A + "]", b.unknown().toString());
        b.close(true);
        assertFalse(book().asked(A));
        SaleBook c = book();
        c.paid(c.sold(A, "Ann", "x", 10, 5, 1, "EMERALD", 3, 2000));
        c.close(false); // somebody could not be saved
        assertTrue(book().asked(A));
    }

    @Test
    public void damage() throws IOException {
        SaleBook b = book();
        b.tick(HOUR, 1000, false);
        b.paid(b.sold(A, "Ann", "x", 10, 5, 1, "EMERALD", 3, 2000));
        b.close(true);
        String good = new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8);
        Files.write(file().toPath(), (good + "S\t9999\t" + A + "\tAnn\tx\t10.0\t5.0\t1\tEMERALD\t6").getBytes(StandardCharsets.UTF_8));
        b = book();
        assertEquals("half a line has not happened", 61, b.left(A, "EMERALD", 64));
        assertEquals("[]", said.toString());
        b.close(true);
        Files.write(file().toPath(), (good + "nonsense\t.\nS\t1\t" + A + "\tAnn\tx\t10.0\t5.0\t1\tEMERALD\t-6\t.\nP\t77\t" + A + "\t.\n").getBytes(StandardCharsets.UTF_8));
        b = book();
        assertEquals(61, b.left(A, "EMERALD", 64));
        assertEquals(1, said.size());
        assertTrue(new File(file().getPath() + ".broken").exists());
        b.close(true);
        try {
            b.sold(A, "Ann", "x", 10, 5, 1, "EMERALD", 3, 2000);
            throw new AssertionError("closed");
        } catch (IOException e) {
            assertEquals("nothing has changed", 61, b.left(A, "EMERALD", 64));
        }
    }

    @Test
    public void aNewId() throws IOException {
        SaleBook b = book();
        b.tick(HOUR, 1000, false);
        assertFalse("nothing of him", b.move(A, B));
        assertEquals(B, b.roll(B));
        b.seen(A);
        b.sold(A, "Ann", "x", 10, 5, 1, "EMERALD", 3, 2000);
        assertTrue(b.move(A, B));
        assertFalse("asked again at every join", b.move(A, B));
        b = book();
        assertEquals("the goods of this round stay", A, b.roll(B));
        assertEquals(61, b.left(B, "EMERALD", 64));
        assertTrue(b.open(B) && !b.open(A));
        assertEquals(1, b.doubtful(B, 0).size());
        b.tick(HOUR, 1000 + HOUR, false);
        assertEquals("his own from the next round on", B, b.roll(B));
        b.seen(B);
        b.move(A, B);
        assertEquals(B, b.roll(B));
    }

    /** Written by the first version of the special offers: without the money, and without what all players have sold. */
    @Test
    public void aFileOfTheFirstVersion() throws IOException {
        Files.write(file().toPath(), ("R\t3\t1000\t5000\t.\nU\t" + A + "\tEMERALD\t60\t.\nV\t" + A + "\t.\nO\t.\n").getBytes(StandardCharsets.UTF_8));
        SaleBook b = book();
        assertEquals(4, b.left(A, "EMERALD", 64));
        assertEquals(3, b.round().id);
        assertEquals("[]", said.toString());
    }

    @Test
    public void whatEverybodyTogetherHasSold() throws IOException {
        SaleBook b = book();
        b.begin(HOUR, 1000 * HOUR);
        b.paid(b.sold(A, "Ann", "x", 10, 0, 1, "EMERALD", 5, 2 * HOUR));
        b.paid(b.sold(B, "Bob", "x", 7, 0, 1, "EMERALD", 2, 30 * HOUR));
        b.refused(b.sold(B, "Bob", "x", 100, 0, 1, "EMERALD", 50, 30 * HOUR));
        b.move(A, B);
        for (int i = 0; i < 2; i++) {
            assertEquals("7 17.0", b.total("EMERALD", 0).amount + " " + b.total("EMERALD", 0).earned);
            assertEquals("from then on", "2 7.0", b.total("EMERALD", 7 * HOUR).amount + " " + b.total("EMERALD", 7 * HOUR).earned);
            assertEquals("both are his now", "7 17.0", b.sold(B, "EMERALD").amount + " " + b.sold(B, "EMERALD").earned);
            assertEquals(0, b.total("COAL", 0).amount);
            b.close(true);
            b = book();
        }
        b.begin(1000 * HOUR, 2000 * HOUR);
        assertEquals(0, b.total("EMERALD", 0).amount);
        assertEquals(0, b.sold(B, "EMERALD").earned, 0);
    }
}
