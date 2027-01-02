package me.tearsmilk.bossfy;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.ability.impl.Slam;
import me.tearsmilk.bossfy.arena.Cuboid;
import me.tearsmilk.bossfy.arena.Spot;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LogicTest {

    private static double sum(DamageLedger l) {
        return l.ranking().stream().mapToDouble(s -> s.damage).sum();
    }

    @Test
    public void ledgerAlwaysBalances() {
        Random r = new Random(5);
        for (int round = 0; round < 200; round++) {
            DamageLedger l = new DamageLedger(500);
            UUID[] ids = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
            for (int i = 0; i < 300 && !l.dead(); i++) {
                int what = r.nextInt(12);
                if (what == 0) {
                    l.heal(r.nextDouble() * 80);
                } else if (what == 1) {
                    l.grow(r.nextDouble() * 20);
                } else {
                    l.hit(ids[r.nextInt(3)], "p", r.nextDouble() * 30);
                }
                assertEquals(l.max() - l.health(), sum(l), 1e-6);
            }
            if (!l.ranking().isEmpty()) {
                assertEquals(1, l.ranking().stream().mapToDouble(s -> s.part).sum(), 1e-9);
            }
        }
    }

    @Test
    public void placesBesideAnArenaAreOutsideOfIt() {
        Cuboid box = new Cuboid(-71, 60, 5, -29, 77, 47);
        int n = 0;
        for (int[] at = box.beside(0); at != null; at = box.beside(++n)) {
            assertFalse(box.contains(at[0], 65, at[1], 2));
        }
        assertEquals(24, n);
    }

    @Test
    public void overkillAndHealingGiveNothing() {
        DamageLedger l = new DamageLedger(100);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertEquals(30, l.hit(a, "a", 30), 0);
        assertEquals(30, l.heal(1000), 0);
        assertEquals(0, sum(l), 0);
        l.hit(a, "a", 25);
        assertEquals(75, l.hit(b, "b", 5000), 0);
        assertTrue(l.dead());
        assertEquals(0, l.hit(a, "a", 5), 0);
        assertEquals(0, l.heal(50), 0);
        assertEquals(0.75, l.share(b).part, 1e-9);
        assertEquals(1, l.share(b).place);
        assertEquals(2, l.share(a).place);
        assertEquals(0, new DamageLedger(5).hit(a, "a", Double.NaN), 0);
        assertEquals(0, new DamageLedger(5).hit(a, "a", -4), 0);
    }

    @Test
    public void areasHitWhereTheyAreDrawn() {
        Location c = new Location(null, 10, 64, 10);
        for (Area a : new Area[] {Area.circle(c, 5), Area.ring(c, 3, 6), Area.line(c, new Vector(1, 0, 1), 8, 3), Area.cone(c, new Vector(0, 0, 1), 7, 90)}) {
            assertFalse(a.outline(0.5).isEmpty());
            for (Location p : a.outline(0.5)) { // a hair to the inside of the border is hit, or the hair is on the other side
                if (p.toVector().distance(c.toVector()) < 0.6) {
                    continue; // the tip of a cone always hits
                }
                int in = 0;
                for (int i = 0; i < 16; i++) {
                    in += a.contains(p.clone().add(Math.cos(i * Math.PI / 8) * 0.05, 0, Math.sin(i * Math.PI / 8) * 0.05)) ? 1 : 0;
                }
                assertTrue("border point " + p, in > 0 && in < 16);
            }
            for (Location p : a.fill(1)) {
                assertTrue(a.contains(p));
            }
        }
        assertFalse(Area.ring(c, 3, 6).contains(c));
        assertFalse(Area.circle(c, 5).contains(c.clone().add(0, 4, 0)));
        assertTrue(Area.line(c, new Vector(1, 0, 0), 8, 3).contains(c.clone().add(7, 0, 1.4)));
        assertFalse(Area.line(c, new Vector(1, 0, 0), 8, 3).contains(c.clone().add(-1, 0, 0)));
    }

    @Test
    public void spotsSurviveTheFile() {
        Spot s = Spot.parse(new Spot(-10.5, 64, 7.25, -90, 12.5f).toString());
        assertEquals(-10.5, s.x, 0);
        assertEquals(-90, s.yaw, 0);
    }

    private static List<String> read(String yaml, BossRegistry[] out) throws Exception {
        AbilityRegistry a = new AbilityRegistry();
        a.register("slam", Slam::new);
        a.register("volley", p -> (Ability) ctx -> { });
        BossRegistry r = new BossRegistry(a);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        Problems p = new Problems("ru_ru");
        r.load(y, p);
        out[0] = r;
        return p.list();
    }

    @Test
    public void mistakesAreReportedWithTheirPlace() throws Exception {
        BossRegistry[] r = new BossRegistry[1];
        List<String> p = read("themes: {a: A}\nbosses:\n"
                + "  good:\n    theme: a\n    health: {base: 100}\n    phases: [{at: 100, abilities: [{type: slam, radius: many, dmage: 5}, {type: nothing}, 7]}]\n"
                + "  wrong_mob:\n    theme: a\n    entity: UNICORN\n    phases: [{at: 100}]\n"
                + "  arrow:\n    theme: a\n    entity: ARROW\n    phases: [{at: 100}]\n"
                + "  empty:\n    theme: b\n"
                + "  text: 5\n", r);
        assertNotNull(r[0].get("GOOD"));
        assertEquals(1, r[0].all().size());
        assertEquals(1, r[0].get("good").phases.get(0).abilities.size());
        String all = String.join("\n", p);
        assertTrue(all, all.contains("good, phase 1, ability 1 (slam): 'radius' must be a number"));
        assertTrue(all, all.contains("unknown setting 'dmage', did you mean 'damage'?"));
        assertTrue(all, all.contains("unknown ability type 'nothing', known: slam, volley"));
        assertTrue(all, all.contains("ability 3 must look like"));
        assertTrue(all, all.contains("wrong_mob: 'entity'"));
        assertTrue(all, all.contains("theme 'b' is not"));
        assertTrue(all, all.contains("text must be a block"));
        assertNull(r[0].get("arrow"));
    }

    @Test
    public void healthGrowsWithFighters() throws Exception {
        BossRegistry[] r = new BossRegistry[1];
        assertEquals(0, read("themes: {a: A}\nbosses: {x: {theme: a, health: {base: 100, per-fighter: 50, max: 220}, phases: [{at: 100}]}}", r).size());
        assertEquals(100, r[0].get("x").healthFor(1), 0);
        assertEquals(200, r[0].get("x").healthFor(3), 0);
        assertEquals(220, r[0].get("x").healthFor(9), 0);
    }

    private static void keys(org.bukkit.configuration.ConfigurationSection a, String name, YamlConfiguration b) {
        for (String k : a.getKeys(true)) {
            assertTrue(name + " has no " + k, b.contains(k));
        }
    }

    @Test
    public void bothLanguagesHaveTheSameTexts() {
        YamlConfiguration ru = YamlConfiguration.loadConfiguration(new InputStreamReader(getClass().getResourceAsStream("/messages_ru_ru.yml"), StandardCharsets.UTF_8));
        YamlConfiguration en = YamlConfiguration.loadConfiguration(new InputStreamReader(getClass().getResourceAsStream("/messages_en_en.yml"), StandardCharsets.UTF_8));
        assertTrue(ru.getKeys(true).size() > 50);
        keys(ru, "en", en);
        keys(en, "ru", ru);
    }
}
