package me.tearsmilk.systematic.trap;

import me.tearsmilk.systematic.util.Nbt;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ShapeTest {

    // ------------------------------------------------ a small writer of NBT for the tests

    private static void named(DataOutputStream o, String name, Object v) throws IOException {
        o.writeByte(type(v));
        o.writeUTF(name);
        payload(o, v);
    }

    private static int type(Object v) {
        if (v instanceof Byte) return 1;
        if (v instanceof Short) return 2;
        if (v instanceof Integer) return 3;
        if (v instanceof byte[]) return 7;
        if (v instanceof String) return 8;
        if (v instanceof List) return 9;
        if (v instanceof Map) return 10;
        if (v instanceof int[]) return 11;
        throw new IllegalArgumentException(String.valueOf(v));
    }

    @SuppressWarnings("unchecked")
    private static void payload(DataOutputStream o, Object v) throws IOException {
        switch (type(v)) {
            case 1 -> o.writeByte((Byte) v);
            case 2 -> o.writeShort((Short) v);
            case 3 -> o.writeInt((Integer) v);
            case 7 -> { o.writeInt(((byte[]) v).length); o.write((byte[]) v); }
            case 8 -> { byte[] b = ((String) v).getBytes(StandardCharsets.UTF_8); o.writeShort(b.length); o.write(b); }
            case 9 -> { List<Object> l = (List<Object>) v; o.writeByte(l.isEmpty() ? 0 : type(l.get(0))); o.writeInt(l.size()); for (Object x : l) payload(o, x); }
            case 10 -> { for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) named(o, e.getKey(), e.getValue()); o.writeByte(0); }
            case 11 -> { o.writeInt(((int[]) v).length); for (int x : (int[]) v) o.writeInt(x); }
            default -> throw new IllegalStateException();
        }
    }

    static byte[] file(Map<String, Object> root, boolean gzip) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(gzip ? new GZIPOutputStream(bytes) : bytes)) {
            named(o, "", root);
        }
        return bytes.toByteArray();
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Shape read(Map<String, Object> root, String name) throws IOException {
        Map<String, Object> back = Nbt.read(new ByteArrayInputStream(file(root, true)));
        return name.endsWith(".nbt") ? Shape.structure(back, name) : Shape.sponge(back, name, true);
    }

    /** 3x2x3: a floor of stone, one stair on top in the middle, air elsewhere. Palette 0 air, 1 stone, 2 stairs. */
    private static byte[] blocks() {
        byte[] b = new byte[18];
        for (int i = 0; i < 9; i++) b[i] = 1;
        b[9 + 4] = 2;
        return b;
    }

    private static final Map<String, Object> PALETTE = map("minecraft:air", 0, "minecraft:stone", 1, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]", 2);

    @Test
    public void spongeVersion2WithTheOriginOfWorldEdit() throws Exception {
        Map<String, Object> root = map("Version", 2, "Width", (short) 3, "Height", (short) 2, "Length", (short) 3,
                "Palette", PALETTE, "PaletteMax", 3, "BlockData", blocks(), "Offset", new int[] {100, 64, 200},
                "Metadata", map("WEOffsetX", -1, "WEOffsetY", -1, "WEOffsetZ", -1));
        Shape s = read(root, "a.schem");
        assertEquals("air is left out", 10, s.cells().size());
        assertEquals(new Box(-1, -1, -1, 1, 0, 1), s.at(0, 0, 0));
        assertTrue(s.cells().contains(new Shape.Cell(0, 0, 0, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]")));
        assertTrue(s.cells().contains(new Shape.Cell(-1, -1, 1, "minecraft:stone")));
    }

    @Test
    public void centerIgnoresTheOffset() throws Exception {
        Map<String, Object> root = map("Version", 2, "Width", (short) 3, "Height", (short) 2, "Length", (short) 3,
                "Palette", PALETTE, "BlockData", blocks(), "Metadata", map("WEOffsetX", -6, "WEOffsetY", -1, "WEOffsetZ", 1));
        Map<String, Object> back = Nbt.read(new ByteArrayInputStream(file(root, true)));
        assertEquals("offset: the copy point stood outside", new Box(-6, -1, 1, -4, 0, 3), Shape.sponge(back, "o.schem", true).at(0, 0, 0));
        assertEquals("center", new Box(-1, -1, -1, 1, 0, 1), Shape.sponge(back, "o.schem", false).at(0, 0, 0));
    }

    @Test
    public void theOwnersFile() throws Exception {
        java.io.File f = new java.io.File("src/main/resources/traps/trap_one.schem");
        Shape s = Shape.load(f, false);
        assertEquals(new Box(-3, -1, -3, 3, 5, 3), s.at(0, 0, 0));
        assertTrue("7^3 - 5^3 at most", s.cells().size() <= 218 && s.cells().size() > 150);
        for (Shape.Cell c : s.cells()) {
            assertTrue("nothing inside: " + c, Math.abs(c.dx()) == 3 || Math.abs(c.dz()) == 3 || c.dy() == -1 || c.dy() == 5);
        }
    }

    @Test
    public void theSecondFile() throws Exception {
        Shape s = Shape.load(new java.io.File("src/main/resources/traps/trap_two.schem"), false);
        assertEquals(new Box(-3, -1, -3, 3, 5, 3), s.frameAt(0, 0, 0));
        assertEquals(s.frameAt(0, 0, 0), Shape.load(new java.io.File("src/main/resources/traps/trap_two.schem"), true).frameAt(0, 0, 0));
        for (Shape.Cell c : s.cells()) {
            assertTrue("nothing inside: " + c, Math.abs(c.dx()) == 3 || Math.abs(c.dz()) == 3 || c.dy() == -1 || c.dy() == 5);
        }
    }

    @Test
    public void theFrameKeepsTheAir() throws Exception {
        Shape s = Shape.load(new java.io.File("src/main/resources/traps/trap_one.schem"), false);
        assertEquals(new Box(-3, -1, -3, 3, 5, 3), s.frameAt(0, 0, 0));
        assertEquals("the hole in the roof is air", null, s.byPlace().get(Box.key(0, 5, 0)));
        assertEquals(343 - 125 - 1, s.cells().size());
    }

    @Test
    public void spongeVersion3() throws Exception {
        Map<String, Object> root = map("Schematic", map("Version", 3, "Width", (short) 3, "Height", (short) 2, "Length", (short) 3,
                "Offset", new int[] {-1, -1, -1}, "Blocks", map("Palette", PALETTE, "Data", blocks())));
        Shape s = read(root, "b.schem");
        assertEquals(new Box(-1, -1, -1, 1, 0, 1), s.at(0, 0, 0));
        assertEquals(10, s.cells().size());
    }

    @Test
    public void noOriginTheMiddleAndTheFeetAboveTheBottom() throws Exception {
        Map<String, Object> root = map("Version", 2, "Width", (short) 3, "Height", (short) 2, "Length", (short) 3,
                "Palette", PALETTE, "BlockData", blocks(), "Offset", new int[] {0, 0, 0});
        assertEquals(new Box(-1, -1, -1, 1, 0, 1), read(root, "c.schem").at(0, 0, 0));
    }

    @Test
    public void bigPaletteNumbersAreVarints() throws Exception {
        Map<String, Object> pal = new LinkedHashMap<>();
        pal.put("minecraft:air", 0);
        for (int i = 1; i < 200; i++) pal.put("minecraft:stone_" + i, i);
        byte[] data = {(byte) 0xC7, 0x01}; // 199
        Shape s = read(map("Version", 2, "Width", (short) 1, "Height", (short) 1, "Length", (short) 1, "Palette", pal, "BlockData", data), "d.schem");
        assertEquals("minecraft:stone_199", s.cells().get(0).data());
    }

    @Test
    public void structureFile() throws Exception {
        Map<String, Object> root = map("size", List.of(3, 2, 3), "palette", List.of(map("Name", "minecraft:air"), map("Name", "minecraft:glass_pane",
                "Properties", map("east", "true", "north", "false", "south", "false", "waterlogged", "false", "west", "true"))),
                "blocks", List.of(map("pos", List.of(0, 0, 0), "state", 1), map("pos", List.of(1, 1, 1), "state", 0), map("pos", List.of(2, 1, 2), "state", 1)));
        Shape s = read(root, "e.nbt");
        assertEquals(2, s.cells().size());
        assertEquals(new Shape.Cell(-1, -1, -1, "minecraft:glass_pane[east=true,north=false,south=false,waterlogged=false,west=true]"), s.cells().get(0));
        assertEquals(new Shape.Cell(1, 0, 1, s.cells().get(0).data()), s.cells().get(1));
    }

    @Test
    public void builtInBox() {
        Shape s = Shape.box(7, 7, "minecraft:obsidian");
        assertEquals(218, s.cells().size());
        assertEquals(Box.around(10, 64, 10, 7, 7), s.at(10, 64, 10));
        assertEquals(7, s.sizeX());
    }

    @Test
    public void badFiles() throws Exception {
        for (Map<String, Object> bad : List.of(map("Version", 2), map("Version", 2, "Width", (short) 100, "Height", (short) 1, "Length", (short) 1, "Palette", PALETTE, "BlockData", new byte[100]),
                map("Version", 2, "Width", (short) 1, "Height", (short) 1, "Length", (short) 1, "Palette", PALETTE, "BlockData", new byte[] {0}),
                map("Version", 2, "Width", (short) 2, "Height", (short) 1, "Length", (short) 1, "Palette", PALETTE, "BlockData", new byte[] {1}),
                map("Version", 2, "Width", (short) 1, "Height", (short) 1, "Length", (short) 1, "Palette", PALETTE, "BlockData", new byte[] {9}))) {
            try {
                read(bad, "x.schem");
                fail("read: " + bad.keySet());
            } catch (IOException expected) {
                // fine
            }
        }
        try {
            Nbt.read(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
            fail();
        } catch (IOException expected) {
            // fine
        }
        Map<String, Object> plain = Nbt.read(new ByteArrayInputStream(file(map("a", 1), false)));
        assertEquals(1, plain.get("a"));
    }
}
