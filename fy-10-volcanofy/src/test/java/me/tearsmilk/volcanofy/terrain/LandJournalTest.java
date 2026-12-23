package me.tearsmilk.volcanofy.terrain;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class LandJournalTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static LandJournal journal() {
        return new LandJournal("abc", "мир", new UUID(5, 6), -100, -20, 317,
                new ArrayList<>(Arrays.asList("minecraft:stone", "minecraft:oak_leaves[distance=3,persistent=false]")),
                new short[]{-31, 0, 5, 5}, new short[]{-10, 0, 8, 7}, new short[]{4, 0, -30, -30}, new char[]{0, 1, 1, LandJournal.SKIP});
    }

    @Test
    public void comesBackTheSame() throws IOException {
        File f = new File(folder.getRoot(), "sub/abc.vol");
        LandJournal a = journal();
        a.save(f);
        LandJournal b = LandJournal.read(f);
        assertEquals("abc", b.id);
        assertEquals("мир", b.world);
        assertEquals(a.worldId, b.worldId);
        assertEquals(-100, b.baseX);
        assertEquals(-20, b.baseY);
        assertEquals(317, b.baseZ);
        assertEquals(a.states, b.states);
        assertArrayEquals(a.x, b.x);
        assertArrayEquals(a.y, b.y);
        assertArrayEquals(a.z, b.z);
        assertArrayEquals(a.original, b.original);
        assertEquals(0, b.restoredIn);
        assertEquals(a.chunks.keySet(), b.chunks.keySet());
        assertArrayEquals(new int[]{3, 2}, b.chunks.get(LandJournal.chunk(-95 >> 4, 287 >> 4)));
        LandJournal.stamp(f, 123456789L);
        LandJournal c = LandJournal.read(f);
        assertEquals(123456789L, c.restoredIn);
        assertArrayEquals(a.original, c.original);
    }

    @Test
    public void damageIsNoticed() throws IOException {
        byte[] good = journal().bytes();
        for (int length = 0; length < good.length; length += 7) {
            expectRefusal(Arrays.copyOf(good, length));
        }
        for (int i = 16; i < good.length; i += 3) { // 8..15 is the run, any number is fine there
            byte[] bad = good.clone();
            bad[i] ^= 0x10;
            expectRefusal(bad);
        }
    }

    private static void expectRefusal(byte[] data) {
        try {
            LandJournal.read(data);
            fail("read damaged data");
        } catch (IOException expected) {
            // right
        }
    }

    @Test
    public void chunkKeysOfNegativeCoordinates() {
        for (int[] c : new int[][]{{0, 0}, {-1, -1}, {5, -7}, {-1875000, 1875000}}) {
            long k = LandJournal.chunk(c[0], c[1]);
            assertEquals(c[0], LandJournal.chunkX(k));
            assertEquals(c[1], LandJournal.chunkZ(k));
        }
    }

    @Test
    public void saveLeavesNoOldFile() throws IOException {
        File f = new File(folder.getRoot(), "x.vol");
        Files.write(f.toPath(), new byte[]{1, 2, 3});
        journal().save(f);
        assertEquals("abc", LandJournal.read(f).id);
        assertEquals(1, folder.getRoot().list().length);
    }
}
