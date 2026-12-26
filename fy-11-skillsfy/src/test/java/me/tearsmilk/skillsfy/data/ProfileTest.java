package me.tearsmilk.skillsfy.data;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProfileTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static Data read(File f) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(f);
        return Data.read(y);
    }

    private static String text(Data d) {
        Data c = d.copy();
        c.seq = 0;
        c.bound.clear();
        return c.write();
    }

    @Test
    public void everythingComesBackFromTheFile() throws Exception {
        File f = new File(dir.getRoot(), "a.yml");
        Profile p = new Profile(UUID.randomUUID(), f, new Data(), null);
        assertTrue(p.exchange(d -> {
            d.name = "Имя: 'x' # y";
            d.points = 7;
            d.xp.put("mining", 1234.5678901);
            d.xp.put("my.own skill", 3.0);
            d.paid.put("mining", 4);
            d.rewarded.put("mining", 3);
            d.perks.put("a.b", 2);
            d.spent.put("a.b", 5);
            d.settings.put("bar", "off = really");
            d.stats.put("n", 12345678901L);
            d.claims.add(new Claim("1", "nbt:abc|def==", "level|x", 5));
            d.boosters.add(new Booster("b", "*", 1.5, 99, "Кто|то"));
            return true;
        }));
        Data d = read(f);
        assertEquals(p.view().write(), d.write());
        assertEquals("nbt:abc|def==", d.claims.get(0).item);
        assertEquals("off = really", d.settings.get("bar"));
        assertEquals(1.5, d.boosters.get(0).multiplier, 0);
        assertEquals(1, d.bound.size());
    }

    @Test
    public void whatWasGivenOutNeverChanges() {
        Profile p = new Profile(UUID.randomUUID(), new File(dir.getRoot(), "b.yml"), new Data(), null);
        Data was = p.view();
        assertTrue(p.edit(d -> {
            d.points = 3;
            d.xp.put("a", 1.0);
            return true;
        }));
        assertFalse(p.edit(d -> {
            d.points = 100;
            return false;
        }));
        assertEquals(0, was.points);
        assertTrue(was.xp.isEmpty());
        assertEquals(3, p.view().points);
        try {
            p.view().xp.put("a", 5.0);
            assertTrue("the view can be changed", false);
        } catch (UnsupportedOperationException expected) {
            // good
        }
    }

    @Test
    public void editsFromManyThreadsAreAllCounted() throws Exception {
        Profile p = new Profile(UUID.randomUUID(), new File(dir.getRoot(), "c.yml"), new Data(), null);
        AtomicInteger bad = new AtomicInteger();
        Thread[] all = new Thread[4];
        for (int i = 0; i < all.length; i++) {
            all[i] = new Thread(() -> {
                try {
                    for (int n = 0; n < 500; n++) {
                        p.edit(d -> {
                            d.points++;
                            return true;
                        });
                        if (n % 100 == 0) {
                            p.save();
                        }
                    }
                } catch (Exception e) {
                    bad.incrementAndGet();
                }
            });
            all[i].start();
        }
        for (Thread t : all) {
            t.join();
        }
        p.save();
        assertEquals(0, bad.get());
        assertEquals(2000, read(new File(dir.getRoot(), "c.yml")).points);
        assertFalse(p.dirty());
    }

    @Test
    public void aBrokenOneCannotBeChanged() throws Exception {
        File f = new File(dir.getRoot(), "d.yml");
        Profile p = new Profile(UUID.randomUUID(), f, new Data(), "bad");
        assertFalse(p.edit(d -> true));
        p.save();
        assertFalse(f.exists());
    }

    /**
     * A player exchanges scrolls against XP and claims against items. The server dies at any moment; the player file is older than
     * the data. What he has in the hands and in the data together must stay the same.
     */
    @Test
    public void killedAtAnyMomentNothingIsDoubledOrLost() throws Exception {
        for (int round = 0; round < 300; round++) {
            Random r = new Random(round);
            File f = new File(dir.getRoot(), "k" + round + ".yml");
            Profile p = new Profile(UUID.randomUUID(), f, new Data(), null);
            int[] bag = {20, 0}; // scrolls of 100 XP, items
            long[] seq = {0};
            int[] savedBag = bag.clone();
            long savedSeq = 0;
            p.edit(d -> {
                for (int i = 0; i < 10; i++) {
                    d.claims.add(new Claim("c" + i, "x", "y", i));
                }
                return true;
            });
            p.save();
            double played = 0;
            double playedSaved = 0;
            for (int step = 0; step < 60; step++) {
                switch (r.nextInt(6)) {
                    case 0:
                        if (bag[0] > 0) {
                            assertTrue(p.exchange(d -> d.xp.merge("m", 100.0, Double::sum) > 0));
                            playedSaved = played;
                            boolean dies = r.nextInt(8) == 0;
                            if (!dies) { // else: killed between the disk and the inventory
                                seq[0] = p.view().seq;
                                bag[0]--;
                                break;
                            }
                        }
                        // fall through: the server dies
                    case 1:
                        p = new Profile(p.id, f, read(f), null);
                        bag = savedBag.clone();
                        seq[0] = savedSeq;
                        p.settle(seq[0]);
                        played = playedSaved;
                        break;
                    case 2:
                        if (!p.view().claims.isEmpty()) {
                            assertTrue(p.exchange(d -> d.claims.remove(d.claims.size() - 1) != null));
                            seq[0] = p.view().seq;
                            bag[1]++;
                            playedSaved = played; // an exchange writes everything
                        }
                        break;
                    case 3:
                        played += 7;
                        p.edit(d -> d.xp.merge("m", 7.0, Double::sum) > 0);
                        break;
                    case 4:
                        savedBag = bag.clone();
                        savedSeq = seq[0];
                        break;
                    default:
                        p.save();
                        playedSaved = played;
                }
                double xp = p.view().xp("m");
                assertEquals("round " + round + " step " + step, 10, bag[1] + p.view().claims.size());
                assertEquals("round " + round + " step " + step, 20 * 100, bag[0] * 100 + xp - played, 1e-6);
            }
        }
    }

    @Test
    public void undoLeavesWhatCameLater() {
        Profile p = new Profile(UUID.randomUUID(), new File(dir.getRoot(), "u.yml"), new Data(), null);
        p.edit(d -> {
            d.xp.put("m", 50.0);
            d.settings.put("a", "1");
            return true;
        });
        String was = text(p.view());
        try {
            p.exchange(d -> {
                d.xp.put("m", 150.0);
                d.points += 2;
                d.paid.put("m", 1);
                d.settings.put("a", "2");
                d.settings.put("b", "2");
                d.boosters.add(new Booster("b", "m", 2, 5, ""));
                return true;
            });
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        p.edit(d -> d.xp.merge("m", 5.0, Double::sum) > 0);
        assertEquals(1, p.settle(0));
        assertEquals(55, p.view().xp("m"), 0);
        p.edit(d -> d.xp.put("m", 50.0) != null);
        assertEquals(was, text(p.view()));
        assertEquals(0, p.settle(0));
    }
}
