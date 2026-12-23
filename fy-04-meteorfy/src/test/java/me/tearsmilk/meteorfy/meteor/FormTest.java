package me.tearsmilk.meteorfy.meteor;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FormTest {

    @Test
    public void everyShapeHasABodyOfItsSize() {
        for (String shape : Form.SHAPES) {
            for (int size = 1; size <= Form.MAX_SIZE; size++) {
                for (int seed = 0; seed < 6; seed++) {
                    Form f = Form.of(shape, size, 10, true, new Random(seed * 31 + size));
                    String what = shape + " " + size + "/" + seed + ": " + f.core + "+" + f.shell + " radius " + f.radius + " top " + f.top;
                    assertEquals(shape, f.shape);
                    assertTrue(what, f.core > 0 && f.core + f.shell >= size * size);
                    assertTrue(what, f.radius <= size * 2 + 2 && f.top <= size * 2.6 + 6);
                }
            }
        }
    }

    @Test
    public void piecesArriveWhereTheyAreSent() {
        for (int ticks = 10; ticks < 45; ticks += 7) {
            Vector v = Effects.arc(new Vector(14, -3, -9), ticks);
            Vector at = new Vector();
            for (int i = 0; i < ticks; i++) {
                v.setY(v.getY() - 0.04);
                at.add(v);
                v.multiply(0.98);
            }
            assertEquals(0, at.distance(new Vector(14, -3, -9)), 1e-6);
        }
    }

    @Test
    public void chanceLadder() {
        assertEquals(7, Drops.step(5, true), 0);
        assertEquals(3, Drops.step(5, false), 0);
        assertEquals(0.01, Drops.step(0.01, false), 0);
        assertEquals(100, Drops.step(100, true), 0);
        assertEquals(5, Drops.step(4, true), 0);
        assertEquals("0.05", Drops.percent(0.05));
        assertEquals("100", Drops.percent(100));
    }

    @Test
    public void oldTypesFileGetsNewDefaultsAndKeepsTheOwnersChanges() throws Exception {
        String old = new String(Files.readAllBytes(new File("src/test/resources/types-v1.yml").toPath()), StandardCharsets.UTF_8);
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/types.yml"));
        YamlConfiguration now = new YamlConfiguration();
        now.loadFromString(TypesUpgrade.upgrade(old, bundled.getConfigurationSection("types")));
        assertEquals(bundled.getConfigurationSection("types").getValues(true).toString(), now.getConfigurationSection("types").getValues(true).toString());
        assertEquals(2, now.getInt("version"));

        String mine = old.replace("    size: 2\n", "    size: 1\n").replace("price: 500", "price: 777") + "\n  own:\n    size: 3\n    shell: {STONE: 1}\n    core: {STONE: 1}\n";
        now.loadFromString(TypesUpgrade.upgrade(mine, bundled.getConfigurationSection("types")));
        assertEquals(1, now.getInt("types.stone.size"));
        assertEquals(100, now.getInt("types.stone.loot.core.chance", 100));
        assertEquals(777, now.getInt("types.stone.shop.price"));
        assertEquals(3, now.getInt("types.own.size"));
        assertTrue(!now.isSet("types.own.shapes"));
        assertEquals(bundled.getInt("types.iron.size"), now.getInt("types.iron.size"));
    }

    /** Side views for a look at the shapes: run with -Dshow=true */
    @Test
    public void show() {
        if (!Boolean.getBoolean("show")) {
            return;
        }
        for (String shape : Form.SHAPES) {
            Form f = Form.of(shape, 6, 10, true, new Random(3));
            System.out.println("== " + shape + " core " + f.core + " shell " + f.shell + " radius " + f.radius + " top " + f.top);
            System.out.println(f.picture());
        }
    }
}
