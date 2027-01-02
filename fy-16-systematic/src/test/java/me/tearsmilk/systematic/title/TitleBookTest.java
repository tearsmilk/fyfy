package me.tearsmilk.systematic.title;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TitleBookTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();
    private File file;
    private TitleBook book;

    @Before
    public void open() throws IOException {
        file = new File(dir.getRoot(), "data/titles.txt");
        book = new TitleBook(file, quiet());
    }

    private static Logger quiet() {
        Logger l = Logger.getAnonymousLogger();
        l.setUseParentHandlers(false);
        return l;
    }

    private void again() throws IOException {
        book.close();
        book = new TitleBook(file, quiet());
    }

    @Test
    public void copiesNeverStackAndOneIsActive() throws IOException {
        long one = book.add(A, "Ann", "loli", "test");
        long two = book.add(A, "Ann", "loli", "test");
        assertEquals("two copies of the same title are two entries", 2, book.collection(A).size());
        assertTrue(one != two);
        assertTrue(book.activate(A, two));
        assertFalse("not his", book.activate(B, one));
        again();
        assertEquals(two, book.active(A));
        assertEquals(2, book.collection(A).size());
        assertTrue(book.activate(A, 0));
        assertEquals(0, book.active(A));
    }

    @Test
    public void aTagIsUsedOnce() throws IOException {
        long one = book.add(A, "Ann", "loli", "test");
        book.activate(A, one);
        long t1 = book.tag(A, one);
        assertTrue(t1 != 0);
        assertEquals("making it a tag takes it off", 0, book.active(A));
        assertTrue(book.collection(A).isEmpty());
        assertEquals("not twice", 0, book.tag(A, one));
        book.out(one);
        assertTrue(book.isOut(one, t1));
        assertFalse("another token is no tag of it", book.isOut(one, t1 + 1));
        assertFalse("a tag cannot be set", book.activate(A, one));
        assertTrue("traded to Bob, he uses it", book.use(one, t1, B, "Bob"));
        assertEquals(1, book.collection(B).size());
        assertFalse("a duplicated item gives nothing", book.use(one, t1, C, "Cid"));
        assertFalse(book.isOut(one, t1));
        long t2 = book.tag(B, one);
        book.out(one);
        assertTrue("a new tag of the same copy has a new token", t2 != 0 && t2 != t1);
        assertFalse("so the old item stays dead", book.use(one, t1, C, "Cid"));
        assertFalse(book.owner(one, t1, C, "Cid", "x"));
        again();
        assertTrue(book.isOut(one, t2));
        assertTrue(book.use(one, t2, C, "Cid"));
        assertEquals(1, book.collection(C).size());
        assertFalse("no such copy", book.use(999, t1, C, "Cid"));
    }

    @Test
    public void aCrashWhileTheTagIsMade() throws IOException {
        long one = book.add(A, "Ann", "loli", "test");
        long two = book.add(A, "Ann", "loli", "test");
        long t1 = book.tag(A, one);
        book.tag(A, two);
        again();
        assertEquals("both on their way", 2, book.pending(A).size());
        assertTrue("the token survives a restart", book.isOut(one, t1));
        assertTrue("on its way it is no copy in the collection", book.collection(A).isEmpty());
        book.out(one); // found in his saved inventory
        book.back(two); // never arrived
        assertTrue(book.isOut(one, t1));
        assertEquals(1, book.collection(A).size());
        assertEquals(two, book.collection(A).get(0).id());
        assertTrue(book.pending(A).isEmpty());
        long three = book.add(A, "Ann", "loli", "test");
        long t3 = book.tag(A, three);
        assertTrue("a tag that was saved but not yet marked can be used too", book.use(three, t3, B, "Bob"));
    }

    @Test
    public void halfALineAndANewId() throws IOException {
        long one = book.add(A, "Ann", "loli", "test");
        book.activate(A, one);
        book.close();
        Files.writeString(file.toPath(), "1\tADD\t77\t" + B + "\tBob\tloli\tcut", StandardOpenOption.APPEND);
        again();
        assertNull("a line the server did not finish never was", book.get(77));
        assertTrue(book.move(A, C));
        again();
        assertEquals(one, book.active(C));
        assertEquals(1, book.collection(C).size());
        assertTrue(book.collection(A).isEmpty());
        assertTrue("numbers go on", book.add(A, "Ann", "loli", "x") > one);
    }

    @Test
    public void afterAWipeEveryTagGoesBackToItsLastOwner() throws IOException {
        long one = book.add(A, "Ann", "loli", "test");
        long two = book.add(A, "Ann", "loli", "test");
        long three = book.add(B, "Bob", "loli", "test");
        long kept = book.add(B, "Bob", "loli", "test");
        long t1 = book.tag(A, one);
        book.out(one);
        long t2 = book.tag(A, two);
        book.out(two);
        book.tag(B, three); // the server died while it was made
        assertTrue("sold on the auction to Cid", book.owner(one, t1, C, "Cid", "auction"));
        assertTrue("the same owner again is harmless", book.owner(one, t1, C, "Cid", "auction"));
        assertFalse("a copy in a collection has no tag", book.owner(kept, 0, C, "Cid", "x"));
        assertEquals(3, book.outstanding().size());
        again();
        assertEquals(C, book.get(one).owner());
        assertEquals(3, book.returnAll("wipe"));
        assertEquals(1, book.collection(C).size());
        assertEquals("his tag was with him", 1, book.collection(A).size());
        assertEquals(2, book.collection(B).size());
        assertTrue(book.outstanding().isEmpty());
        assertFalse("a leftover item is dead", book.use(one, t1, A, "Ann"));
        long again1 = book.tag(C, one);
        book.out(one);
        assertFalse("and stays dead when the copy is a tag again", book.use(one, t1, A, "Ann"));
        assertTrue(book.isOut(one, again1));
        book.use(one, again1, C, "Cid");
        again();
        assertEquals(1, book.collection(C).size());
        assertFalse(book.use(two, t2, C, "Cid"));
        assertEquals(0, book.returnAll("again"));
    }

    @Test
    public void theBundledTitles() throws Exception {
        List<String> problems = new ArrayList<>();
        TitleRules rules = new TitleRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/mechanics/titles.yml")), problems);
        assertEquals("[]", problems.toString());
        TitleRules.Title loli = rules.get("loli");
        assertEquals("Лоли", loli.text());
        assertEquals("a gradient from its colour to a lighter one", "<gradient:#3FD8F0:#6FE1F3>Лоли</gradient>", loli.display());
        assertEquals("<gradient:#C8102E:#D54B62>Секрет</gradient>", loli.rarity().display());
        assertEquals("#FFFFFF", TitleRules.lighter("#FFFFFF"));
        assertEquals("an entry of the first version gets its gradient too", "<gradient:#3FD8F0:#6FE1F3>Лоли</gradient>", TitleRules.gradient("&#3FD8F0Лоли", null, null));
        assertEquals("<gradient:#111111:#222222>X</gradient>", TitleRules.gradient("X", List.of("#111111", "#222222"), "#3FD8F0"));
        assertEquals("text with its own colours stays", "&aX&bY", TitleRules.gradient("&aX&bY", null, null));
        assertEquals("secret", loli.rarity().id());
        assertEquals("Секрет", loli.rarity().name());
        assertEquals(4, loli.rarity().order());
        assertEquals("29.12.2026", loli.date());
        YamlConfiguration bad = new YamlConfiguration();
        bad.loadFromString("rarities: {case: {name: K, color: nope, order: 1}}\ntitles: {x: {text: X, rarity: none}, \"bad id\": {text: Y, rarity: case}}");
        problems.clear();
        new TitleRules(bad, problems);
        assertEquals(3, problems.size());
    }
}
