package me.tearsmilk.minesfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ValuesTest {

    private static Values of(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return new Values(yaml);
    }

    private static void says(Values v, String... words) {
        assertEquals(v.problems().toString(), 1, v.problems().size());
        for (String word : words) {
            assertTrue(v.problems().get(0), v.problems().get(0).contains(word));
        }
    }

    @Test
    public void goodAndMissingValuesAreQuiet() throws Exception {
        Values v = of("a: 5.5\nb: 3\nc: true\nd: Seconds\ne: 2-9\nf: 1.50 64 -3 90.0 0.0\ng: {stone: 1, \"oak_log[axis=x]\": 2.5}\nh: 5\ni: {}\nk: 1 2 3\n");
        assertEquals(5.5, v.number("a", 1), 0);
        assertEquals(3, v.whole("b", 1));
        assertTrue(v.flag("c", false));
        assertEquals(TimeUnit.SECONDS, v.constant(TimeUnit.class, "d", TimeUnit.DAYS));
        assertArrayEquals(new int[] {2, 9}, v.range("e", 4, 7));
        assertArrayEquals(new int[] {5, 5}, v.range("h", 4, 7));
        assertArrayEquals(new double[] {1.5, 64, -3, 90, 0}, v.place("f"), 0);
        assertArrayEquals(new double[] {1, 2, 3, 0, 0}, v.place("k"), 0);
        assertEquals("{stone=1.0, oak_log[axis=x]=2.5}", v.shares("g").toString());
        assertTrue(v.shares("i").isEmpty() && v.shares("none").isEmpty());
        assertEquals(7, v.number("none", 7), 0);
        assertTrue(v.flag("none", true));
        assertNull(v.place("none"));
        assertTrue(v.problems().toString(), v.problems().isEmpty());
    }

    @Test
    public void badValuesAreNamed() throws Exception {
        Values v = of("reset-price: 5,5\n");
        assertEquals(-1, v.number("reset-price", -1), 0);
        says(v, "reset-price", "\"5,5\"", "-1 is used");
        v = of("n: .nan\n");
        assertEquals(1.5, v.number("n", 1.5), 0);
        says(v, "1.5 is used");
        v = of("shop: ja\n");
        assertTrue(v.flag("shop", true));
        says(v, "shop", "\"ja\"");
        v = of("mode: soon\n");
        assertEquals(TimeUnit.DAYS, v.constant(TimeUnit.class, "mode", TimeUnit.DAYS));
        says(v, "\"soon\"", "seconds", "days is used");
        v = of("height: 4-x\n");
        assertArrayEquals(new int[] {4, 7}, v.range("height", 4, 7));
        says(v, "4-x");
        v = of("spawn: 5,5 64 3\n");
        assertNull(v.place("spawn"));
        says(v, "spawn", "5,5 64 3");
        v = of("spawn: 5 64\n");
        assertNull(v.place("spawn"));
        says(v, "5 64");
        v = of("blocks: {stone: 5,5, dirt: 2}\n");
        assertEquals(2, v.shares("blocks").get("dirt"), 0);
        v = of("blocks: {stone: \"5,5\", dirt: 2}\n");
        assertEquals("{stone=0.0, dirt=2.0}", v.shares("blocks").toString());
        says(v, "blocks, stone", "\"5,5\"");
        v = of("types: [ores]\n");
        assertTrue(v.shares("types").isEmpty());
        says(v, "types");
    }

    /** The files that come with the plugin give no warning. */
    @Test
    public void thePresetsAreClean() throws Exception {
        File[] all = new File("src/main/resources/types").listFiles();
        assertTrue(all.length > 20);
        for (File f : all) {
            Values v = new Values(SafeFile.parse(Files.readAllBytes(f.toPath())));
            v.range("height", 4, 7);
            v.number("price", -1);
            v.number("density", 70);
            v.whole("spacing", 3);
            assertTrue(f.getName(), !v.shares("blocks").isEmpty() && v.problems().isEmpty());
        }
    }
}
