package me.tearsmilk.startyfy.axe;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AxeLogicTest {

    /** A little game: knows a few blocks and their properties. */
    static final Blocks GAME = new Blocks() {
        private final List<String> known = Arrays.asList("air", "stone", "dirt", "grass_block", "water", "white_wool", "red_wool",
                "oak_stairs[facing=north,half=bottom,shape=straight]", "birch_stairs[facing=north,half=bottom,shape=straight]", "oak_log[axis=y]");

        @Override
        public State find(String word) {
            State s;
            try {
                s = State.of(word);
            } catch (IllegalArgumentException e) {
                return null;
            }
            for (String k : known) {
                State base = State.of(k);
                if (base.type.equals(s.type)) {
                    Map<String, String> all = new HashMap<>(base.properties());
                    for (Map.Entry<String, String> e : s.properties().entrySet()) {
                        if (!all.containsKey(e.getKey()) || e.getValue().equals("nonsense")) {
                            return null;
                        }
                        all.put(e.getKey(), e.getValue());
                    }
                    return base.with(all);
                }
            }
            return null;
        }

        @Override
        public boolean solid(State s) {
            return !s.isAir() && !liquid(s);
        }

        @Override
        public boolean liquid(State s) {
            return s.type.equals("minecraft:water");
        }

        @Override
        public Boolean tagged(State s, String tag) {
            return tag.equals("wool") ? s.type.endsWith("_wool") : null;
        }

        @Override
        public boolean isTag(String tag) {
            return tag.equals("wool");
        }
    };

    private static State s(String text) {
        return State.of(text);
    }

    // ---------------------------------------------------------------- states and turns

    @Test
    public void statesAreOnePerText() {
        assertSame(s("stone"), s("minecraft:stone"));
        assertSame(s("oak_stairs[half=top,facing=north]"), s("minecraft:oak_stairs[facing=north,half=top]"));
        assertEquals("minecraft:oak_stairs[facing=north,half=top]", s("oak_stairs[half=top,facing=north]").text);
        assertSame(s("stone"), s("stone").with("half", "top"));
        for (String bad : new String[] {"", "stone[", "stone[a]", "stone[=b]", "[a=b]"}) {
            try {
                s(bad);
                fail(bad);
            } catch (IllegalArgumentException expected) {
                // good
            }
        }
    }

    @Test
    public void quarterTurns() {
        Turn q = Turn.quarters(1);
        String[][] pairs = {
                {"furnace[facing=north,lit=false]", "furnace[facing=east,lit=false]"},
                {"furnace[facing=west,lit=true]", "furnace[facing=north,lit=true]"},
                {"dispenser[facing=up,triggered=false]", "dispenser[facing=up,triggered=false]"},
                {"oak_log[axis=x]", "oak_log[axis=z]"}, {"oak_log[axis=y]", "oak_log[axis=y]"},
                {"oak_sign[rotation=0,waterlogged=false]", "oak_sign[rotation=4,waterlogged=false]"},
                {"oak_sign[rotation=13,waterlogged=false]", "oak_sign[rotation=1,waterlogged=false]"},
                {"oak_fence[east=true,north=false,south=false,waterlogged=false,west=false]", "oak_fence[east=false,north=false,south=true,waterlogged=false,west=false]"},
                {"cobblestone_wall[east=low,north=tall,south=none,up=true,waterlogged=false,west=none]", "cobblestone_wall[east=tall,north=none,south=low,up=true,waterlogged=false,west=none]"},
                {"rail[shape=north_south]", "rail[shape=east_west]"}, {"rail[shape=ascending_east]", "rail[shape=ascending_south]"},
                {"rail[shape=south_east]", "rail[shape=south_west]"}, {"rail[shape=south_west]", "rail[shape=north_west]"},
                {"rail[shape=north_west]", "rail[shape=north_east]"}, {"rail[shape=north_east]", "rail[shape=south_east]"},
                {"jigsaw[orientation=north_up]", "jigsaw[orientation=east_up]"}, {"jigsaw[orientation=up_north]", "jigsaw[orientation=up_east]"},
                {"oak_stairs[facing=east,half=top,shape=inner_left]", "oak_stairs[facing=south,half=top,shape=inner_left]"},
                {"redstone_wire[east=up,north=side,power=3,south=none,west=none]", "redstone_wire[east=side,north=none,power=3,south=up,west=none]"}};
        for (String[] p : pairs) {
            assertSame(p[0], s(p[1]), q.turn(s(p[0])));
        }
    }

    @Test
    public void mirrors() {
        assertSame(s("oak_stairs[facing=west,half=top,shape=inner_right]"), Turn.mirror('x').turn(s("oak_stairs[facing=east,half=top,shape=inner_left]")));
        assertSame(s("oak_stairs[facing=east,half=top,shape=inner_right]"), Turn.mirror('z').turn(s("oak_stairs[facing=east,half=top,shape=inner_left]")));
        assertSame(s("oak_stairs[facing=east,half=bottom,shape=inner_left]"), Turn.mirror('y').turn(s("oak_stairs[facing=east,half=top,shape=inner_left]")));
        assertSame(s("chest[facing=north,type=right,waterlogged=false]"), Turn.mirror('x').turn(s("chest[facing=north,type=left,waterlogged=false]")));
        assertSame(s("stone_slab[type=top]"), Turn.mirror('y').turn(s("stone_slab[type=bottom]")));
        assertSame(s("stone_slab[type=double]"), Turn.mirror('y').turn(s("stone_slab[type=double]")));
        assertSame(s("oak_door[facing=south,half=lower,hinge=right,open=false]"), Turn.mirror('z').turn(s("oak_door[facing=north,half=lower,hinge=left,open=false]")));
        assertSame(s("oak_sign[rotation=8]"), Turn.mirror('z').turn(s("oak_sign[rotation=0]")));
        assertSame(s("oak_sign[rotation=12]"), Turn.mirror('x').turn(s("oak_sign[rotation=4]")));
        assertSame(s("brown_mushroom_block[down=true,east=false,north=true,south=false,up=false,west=true]"),
                Turn.mirror('y').turn(s("brown_mushroom_block[down=false,east=false,north=true,south=false,up=true,west=true]")));
        assertSame(s("pointed_dripstone[thickness=tip,vertical_direction=down]"), Turn.mirror('y').turn(s("pointed_dripstone[thickness=tip,vertical_direction=up]")));
        assertSame(s("rail[shape=north_west]"), Turn.mirror('x').turn(s("rail[shape=north_east]")));
        assertSame(s("lever[face=ceiling,facing=north,powered=false]"), Turn.mirror('y').turn(s("lever[face=floor,facing=north,powered=false]")));
    }

    /** Four quarters, two halves and two equal mirrors change nothing: for a list of all shapes of directions. */
    @Test
    public void turnsComeBack() {
        List<State> all = new ArrayList<>();
        for (String f : new String[] {"north", "east", "south", "west"}) {
            for (String sh : new String[] {"straight", "inner_left", "inner_right", "outer_left", "outer_right"}) {
                all.add(s("oak_stairs[facing=" + f + ",half=top,shape=" + sh + "]"));
            }
            for (String t : new String[] {"up", "down"}) {
                all.add(s("crafter[orientation=" + t + "_" + f + "]"));
            }
            all.add(s("crafter[orientation=" + f + "_up]"));
            all.add(s("rail[shape=ascending_" + f + "]"));
        }
        for (String r : new String[] {"north_south", "east_west", "south_east", "south_west", "north_west", "north_east"}) {
            all.add(s("rail[shape=" + r + "]"));
        }
        for (int i = 0; i < 16; i++) {
            all.add(s("oak_sign[rotation=" + i + "]"));
        }
        all.add(s("vine[east=true,north=false,south=true,up=true,west=false]"));
        for (State st : all) {
            State t = st;
            for (int i = 0; i < 4; i++) {
                t = Turn.quarters(1).turn(t);
                assertSame(st + " " + i, Turn.quarters(i + 1).turn(st), t);
            }
            assertSame(st, t);
            for (char axis : new char[] {'x', 'y', 'z'}) {
                assertSame(st, Turn.mirror(axis).turn(Turn.mirror(axis).turn(st)));
            }
            if (!st.text.contains("shape=inner") && !st.text.contains("shape=outer")) {
                assertSame(st.text, Turn.quarters(2).turn(st), Turn.mirror('z').turn(Turn.mirror('x').turn(st)));
            }
        }
    }

    // ---------------------------------------------------------------- box and shapes

    @Test
    public void boxes() {
        Box b = new Box(5, 9, -3, 1, 2, 4);
        assertEquals("1 2 -3 5 9 4", b.toString());
        assertEquals(5 * 8 * 8, b.volume());
        assertEquals("1 2 -3 5 12 4", b.expand(0, 1, 0, 3).toString());
        assertEquals("-2 2 -3 5 9 4", b.expand(-1, 0, 0, 3).toString());
        assertEquals("1 5 -3 5 9 4", b.contract(0, 1, 0, 3).toString());
        assertEquals("1 2 -3 5 6 4", b.contract(0, -1, 0, 3).toString());
        assertNull(b.contract(1, 0, 0, 5));
        assertNotNull(b.contract(1, 0, 0, 4));
        assertEquals("5 9 4 5 9 4", b.cut(new Box(5, 9, 4, 50, 50, 50)).toString());
        assertNull(b.cut(new Box(6, 9, 4, 50, 50, 50)));
        assertEquals(new Box(Integer.MAX_VALUE / 2, 0, 0, 0, 255, 0).volume(), (Integer.MAX_VALUE / 2 + 1L) * 256);
    }

    private static int count(Shape s) {
        int n = 0;
        Box b = s.box.grow(1);
        for (int x = b.x1; x <= b.x2; x++) {
            for (int y = b.y1; y <= b.y2; y++) {
                for (int z = b.z1; z <= b.z2; z++) {
                    if (s.contains(x, y, z)) {
                        assertTrue("inside of its box", s.box.contains(x, y, z));
                        n++;
                    }
                }
            }
        }
        return n;
    }

    @Test
    public void shapes() {
        Box b = new Box(0, 0, 0, 4, 3, 5);
        assertEquals(120, count(Shape.all(b)));
        assertEquals((30 - 12) * 4, count(Shape.walls(b)));
        assertEquals(120 - 3 * 2 * 4, count(Shape.outline(b)));
        assertEquals(1, count(Shape.ellipsoid(7, 7, 7, 0, 0, 0, false)));
        for (int r = 1; r < 9; r++) {
            Shape full = Shape.ellipsoid(3, -4, 9, r, r, r, false);
            Shape hollow = Shape.ellipsoid(3, -4, 9, r, r, r, true);
            assertTrue(full.contains(3 + r, -4, 9) && full.contains(3, -4 - r, 9) && !full.contains(3, -4, 9 + r + 1));
            assertTrue(hollow.contains(3 + r, -4, 9));
            assertFalse(hollow.contains(3, -4, 9));
            double ideal = 4 / 3.0 * Math.PI * Math.pow(r + .5, 3);
            assertEquals(ideal, count(full), ideal * .35);
            Shape cyl = Shape.cylinder(0, 5, 0, r, r, 3, false);
            assertEquals(Math.PI * (r + .5) * (r + .5) * 3, count(cyl), Math.PI * (r + .5) * (r + .5) * 3 * .3);
            assertFalse(Shape.cylinder(0, 5, 0, r, r, 3, true).contains(0, 6, 0));
        }
        assertEquals(1 + 9 + 25 + 49, count(Shape.pyramid(0, 0, 0, 4, false)));
        assertEquals(1 + 8 + 16 + 24, count(Shape.pyramid(0, 0, 0, 4, true)));
    }

    // ---------------------------------------------------------------- patterns and masks

    private static Pattern p(String text) throws Pattern.Wrong {
        return Pattern.parse(text, GAME, new Pattern.Extra());
    }

    @Test
    public void patterns() throws Exception {
        Random r = new Random(5);
        Pattern mix = p("70%stone,30%oak_log[axis=x]");
        int stone = 0;
        for (int i = 0; i < 10000; i++) {
            State at = mix.at(i, 0, 0, State.AIR, r);
            assertTrue(at == s("stone") || at == s("oak_log[axis=x]"));
            stone += at == s("stone") ? 1 : 0;
        }
        assertEquals(7000, stone, 200);
        int[] two = new int[2];
        Pattern even = p("stone,dirt");
        for (int i = 0; i < 10000; i++) {
            two[even.at(0, 0, 0, State.AIR, r) == s("stone") ? 0 : 1]++;
        }
        assertEquals(5000, two[0], 200);
        assertSame(s("oak_stairs[facing=north,half=bottom,shape=straight]"), p("oak_stairs").at(0, 0, 0, State.AIR, r));
        State old = s("oak_stairs[facing=west,half=top,shape=inner_left]");
        assertSame(s("birch_stairs[facing=west,half=top,shape=inner_left]"), p("^birch_stairs").at(0, 0, 0, old, r));
        assertSame(s("oak_stairs[facing=west,half=bottom,shape=inner_left]"), p("^[half=bottom]").at(0, 0, 0, old, r));
        assertSame(s("stone"), p("^[half=bottom]").at(0, 0, 0, s("stone"), r));
        assertSame(old, p("^[half=nonsense]").at(0, 0, 0, old, r));
    }

    @Test
    public void wrongPatterns() {
        String[][] bad = {{"stoone", "block", "stoone"}, {"stone,", "empty", ""}, {"x%stone", "percent", "x%stone"}, {"-5%stone", "percent", "-5%stone"},
                {"NaN%stone", "percent", "NaN%stone"}, {"##wood", "tag", "##wood"}, {"hand", "hand", "hand"}, {"#copy", "copy", "#copy"}, {"^[]", "properties", "^[]"},
                {"^[a", "properties", "^[a"}, {"stone[a=b]", "block", "stone[a=b]"}, {"", "empty", ""}, {"5%", "empty", ""}};
        for (String[] b : bad) {
            try {
                p(b[0]);
                fail(b[0]);
            } catch (Pattern.Wrong e) {
                assertEquals(b[0], b[1], e.kind);
                assertEquals(b[0], b[2], e.getMessage());
            }
        }
    }

    private static boolean m(String mask, String... column) throws Pattern.Wrong { // column from below, asks for the second block
        return Mask.parse(mask, GAME).test(y -> y < 0 || y >= column.length ? State.AIR : s(column[y]), 3, 1, 4);
    }

    @Test
    public void masks() throws Exception {
        assertTrue(m("stone,dirt", "air", "dirt"));
        assertFalse(m("!stone,dirt", "air", "dirt"));
        assertTrue(m("!stone,dirt", "air", "water"));
        assertTrue(m("##wool", "air", "red_wool"));
        assertFalse(m("##wool", "air", "stone"));
        assertTrue(m(">grass_block", "grass_block", "air"));
        assertTrue(m("air&>grass_block", "grass_block", "air"));
        assertFalse(m("air&>grass_block", "grass_block", "stone"));
        assertTrue(m("<water", "air", "stone", "water"));
        assertTrue(m("#existing", "air", "stone"));
        assertFalse(m("#existing", "air", "cave_air"));
        assertTrue(m("#liquid", "air", "water"));
        assertFalse(m("#solid", "air", "water"));
        assertTrue(m("oak_stairs", "air", "oak_stairs[facing=west,half=top,shape=straight]"));
        assertTrue(m("oak_stairs[half=top]", "air", "oak_stairs[facing=west,half=top,shape=straight]"));
        assertFalse(m("oak_stairs[half=bottom]", "air", "oak_stairs[facing=west,half=top,shape=straight]"));
        Mask some = Mask.parse("%30", GAME);
        int n = 0;
        for (int i = 0; i < 20000; i++) {
            boolean once = some.test(y -> State.AIR, i % 100, i / 1000, i / 100 % 10);
            assertEquals(once, some.test(y -> State.AIR, i % 100, i / 1000, i / 100 % 10));
            n += once ? 1 : 0;
        }
        assertEquals(6000, n, 300);
        for (String bad : new String[] {"stoone", "#nope", "##nope", "%0", "%x", "!", "stone,,dirt", ""}) {
            try {
                Mask.parse(bad, GAME);
                fail(bad);
            } catch (Pattern.Wrong expected) {
                // good
            }
        }
    }

    // ---------------------------------------------------------------- clipboard

    private static Clip sample() {
        Clip c = new Clip(3, 2, 4, 1, -1, 2);
        Random r = new Random(1);
        String[] kinds = {"stone", "oak_stairs[facing=north,half=top,shape=inner_left]", "oak_log[axis=x]", "chest[facing=west,type=single]"};
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 2; y++) {
                for (int z = 0; z < 4; z++) {
                    int k = r.nextInt(5);
                    c.set(x, y, z, k == 4 ? null : s(kinds[k]), k == 3 ? new Nbt.Tag().set("n", x * 100 + y * 10 + z).set("id", "minecraft:chest") : null);
                }
            }
        }
        return c;
    }

    private static Map<String, String> world(Clip c, int px, int py, int pz) {
        Map<String, String> m = new HashMap<>();
        for (int x = 0; x < c.width; x++) {
            for (int y = 0; y < c.height; y++) {
                for (int z = 0; z < c.length; z++) {
                    if (c.get(x, y, z) != null) {
                        m.put((px + c.offsetX + x) + " " + (py + c.offsetY + y) + " " + (pz + c.offsetZ + z), c.get(x, y, z) + " " + tile(c.tile(x, y, z)));
                    }
                }
            }
        }
        return m;
    }

    private static String tile(Nbt.Tag t) {
        return t == null ? "" : new java.util.TreeMap<>(t).toString();
    }

    @Test
    public void clipTurnsAroundThePlayer() {
        Clip c = sample();
        assertTrue(c.tileCount() > 0);
        for (Turn t : new Turn[] {Turn.NONE, Turn.quarters(1), Turn.quarters(2), Turn.quarters(3), Turn.mirror('x'), Turn.mirror('y'), Turn.mirror('z')}) {
            Map<String, String> want = new HashMap<>();
            for (int x = 0; x < c.width; x++) {
                for (int y = 0; y < c.height; y++) {
                    for (int z = 0; z < c.length; z++) {
                        if (c.get(x, y, z) != null) {
                            int ox = c.offsetX + x;
                            int oy = c.offsetY + y;
                            int oz = c.offsetZ + z;
                            want.put(t.turnX(ox, oz) + " " + t.turnY(oy) + " " + t.turnZ(ox, oz), t.turn(c.get(x, y, z)) + " " + tile(c.tile(x, y, z)));
                        }
                    }
                }
            }
            assertEquals(want, world(c.turn(t), 0, 0, 0));
        }
        Clip four = c.turn(Turn.quarters(1)).turn(Turn.quarters(1)).turn(Turn.quarters(1)).turn(Turn.quarters(1));
        assertEquals(world(c, 5, 6, 7), world(four, 5, 6, 7));
    }

    // ---------------------------------------------------------------- files

    @Test
    public void schemRoundTrip() throws Exception {
        Clip big = new Clip(20, 10, 1, -3, 0, 7); // more than 127 blocks: numbers of two bytes
        for (int i = 0; i < 200; i++) {
            big.set(i % 20, i / 20, 0, s("block" + i), null);
        }
        for (Clip one : new Clip[] {sample(), big}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Schem.write(one, 2586, out);
            Schem.Loaded back = Schem.read(new ByteArrayInputStream(out.toByteArray()), 1000, State::of);
            assertEquals(2586, back.dataVersion);
            assertTrue(back.unknown.isEmpty());
            assertEquals(world(one, 0, 0, 0), world(back.clip, 0, 0, 0));
        }
    }

    @Test
    public void schemUnknownBlocksAndLimits() throws Exception {
        Clip c = new Clip(2, 1, 1, 0, 0, 0);
        c.set(0, 0, 0, s("stone"), null);
        c.set(1, 0, 0, s("future_block[a=b]"), null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Schem.write(c, 1, out);
        Schem.Loaded l = Schem.read(new ByteArrayInputStream(out.toByteArray()), 1000, t -> t.contains("future") ? null : s(t));
        assertEquals("[future_block]", l.unknown.toString());
        assertNull(l.clip.get(1, 0, 0));
        assertSame(s("stone"), l.clip.get(0, 0, 0));
        try {
            Schem.read(new ByteArrayInputStream(out.toByteArray()), 1, State::of);
            fail("limit");
        } catch (Schem.Bad e) {
            assertEquals("big", e.getMessage());
        }
        byte[] all = out.toByteArray();
        for (byte[] bad : new byte[][] {new byte[0], "hello".getBytes(), Arrays.copyOf(all, all.length / 2)}) {
            try {
                Schem.read(new ByteArrayInputStream(bad), 1000, State::of);
                fail("broken file");
            } catch (IOException expected) {
                // good
            }
        }
    }

    /** Version 3 and a version 2 file with a place in a foreign world, written by hand. */
    @Test
    public void schemOtherVersions() throws Exception {
        Nbt.Tag palette = new Nbt.Tag().set("minecraft:stone", 0).set("minecraft:chest[facing=north]", 1);
        Nbt.Tag tile = new Nbt.Tag().set("Id", "minecraft:chest").set("Pos", new int[] {1, 0, 0}).set("Data", new Nbt.Tag().set("Lock", "x"));
        Nbt.Tag three = new Nbt.Tag().set("Schematic", new Nbt.Tag().set("Version", 3).set("DataVersion", 4000).set("Width", (short) 2).set("Height", (short) 1)
                .set("Length", (short) 1).set("Offset", new int[] {4, 5, 6}).set("Blocks", new Nbt.Tag().set("Palette", palette).set("Data", new byte[] {0, 1})
                        .set("BlockEntities", Nbt.Items.ofTags(Arrays.asList(tile)))));
        Schem.Loaded l = Schem.read(gz(three), 100, State::of);
        assertEquals("minecraft:chest[facing=north] {Lock=x, id=minecraft:chest}", world(l.clip, 0, 0, 0).get("5 5 6"));
        assertSame(s("stone"), l.clip.get(0, 0, 0));
        Nbt.Tag two = new Nbt.Tag().set("Version", 2).set("DataVersion", 2586).set("Width", (short) 2).set("Height", (short) 1).set("Length", (short) 1)
                .set("Offset", new int[] {1000, 64, 1000}).set("Metadata", new Nbt.Tag().set("WEOffsetX", -1).set("WEOffsetY", 0).set("WEOffsetZ", 2))
                .set("Palette", palette).set("BlockData", new byte[] {1, 0});
        l = Schem.read(gz(two), 100, State::of);
        assertEquals(-1, l.clip.offsetX);
        assertEquals(2, l.clip.offsetZ);
        assertSame(s("chest[facing=north]"), l.clip.get(0, 0, 0));
    }

    private static ByteArrayInputStream gz(Nbt.Tag t) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(b)) {
            g.write(Nbt.bytes(t));
        }
        return new ByteArrayInputStream(b.toByteArray());
    }

    @Test
    public void nbtKeepsEveryType() {
        Nbt.Items list = new Nbt.Items(8);
        list.add("a");
        Nbt.Items nested = new Nbt.Items(9);
        nested.add(list);
        Nbt.Tag t = new Nbt.Tag().set("b", (byte) 1).set("s", (short) 2).set("i", 3).set("l", 4L).set("f", 5f).set("d", 6d).set("ba", new byte[] {7})
                .set("t", "восемь").set("li", nested).set("e", new Nbt.Items(0)).set("c", new Nbt.Tag().set("x", 1)).set("ia", new int[] {9}).set("la", new long[] {10});
        assertArrayEquals(Nbt.bytes(t), Nbt.bytes(Nbt.read(Nbt.bytes(t))));
        assertEquals(t, Nbt.read(Nbt.bytes(t)));
    }

    @Test
    public void undoLogSurvivesACut() throws Exception {
        File f = File.createTempFile("undo", ".edit");
        UndoLog.Head h = new UndoLog.Head();
        h.world = UUID.randomUUID();
        h.worldName = "мир";
        h.name = "//set stone";
        h.time = 77;
        long first;
        try (UndoLog.Writer w = new UndoLog.Writer(f, h)) {
            UndoLog.Piece a = new UndoLog.Piece(-3, 5);
            for (int i = 0; i < 700; i++) {
                a.add(-48 + i % 16, -64 + i / 256, 80 + i / 16 % 16, i % 3 == 0 ? State.AIR : s("stone"), i == 13 ? new Nbt.Tag().set("k", 1) : null);
            }
            w.write(a);
            first = f.length();
            UndoLog.Piece b = new UndoLog.Piece(0, 0);
            b.add(15, 319, 0, s("dirt"), null);
            w.write(b);
            assertEquals(701, w.blocks());
        }
        try (UndoLog.Reader r = new UndoLog.Reader(f)) {
            assertEquals(h.world, r.head.world);
            assertEquals("мир", r.head.worldName);
            assertEquals("//set stone", r.head.name);
            UndoLog.Piece a = r.next();
            assertEquals(700, a.size);
            assertEquals(-48 + 13, a.x(13));
            assertEquals(-64, a.y(0));
            assertEquals(-62, a.y(699));
            assertEquals(80 + 699 / 16 % 16, a.z(699));
            assertSame(State.AIR, a.states[0]);
            assertSame(s("stone"), a.states[1]);
            assertEquals("{13={k=1}}", a.tiles.toString());
            UndoLog.Piece b = r.next();
            assertEquals("15 319 0", b.x(0) + " " + b.y(0) + " " + b.z(0));
            assertNull(r.next());
        }
        try (UndoLog.Reader r = new UndoLog.Reader(f)) {
            assertEquals(0, UndoLog.unpack(UndoLog.reversed(r).get(0)).cx);
        }
        while (f.length() > first) { // a crash in the second piece: the first one is still there
            try (RandomAccessFile x = new RandomAccessFile(f, "rw")) {
                x.setLength(f.length() - 1);
            }
            try (UndoLog.Reader r = new UndoLog.Reader(f)) {
                assertEquals(700, r.next().size);
                assertNull(r.next());
            }
        }
        assertTrue(f.delete());
    }

    // ---------------------------------------------------------------- terrain

    @Test
    public void smoothing() {
        int[][] flat = new int[9][9];
        for (int[] row : flat) {
            Arrays.fill(row, 70);
        }
        assertTrue(Arrays.deepEquals(flat, Terrain.smooth(flat, 5)));
        flat[4][4] = 90;
        flat[0][0] = Terrain.NONE;
        int[][] out = Terrain.smooth(flat, 1);
        assertTrue(out[4][4] < 80 && out[4][4] > 70 && out[4][5] > 70);
        assertEquals(Terrain.NONE, out[0][0]);
        assertEquals(70, out[8][8]);
    }

    @Test
    public void floodingAndHollow() {
        Box b = new Box(-5, 0, -5, 5, 6, 5);
        Terrain.Bits water = new Terrain.Bits(b);
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                if (x != 2) {
                    water.set(x, 1, z); // a wall at x = 2
                }
            }
        }
        water.set(0, 2, 0);
        assertEquals(7 * 11 + 1, Terrain.connected(water, new int[][] {{0, 1, 0}}, false, 99, 0, 1, 0).count());
        assertEquals(7 * 11, Terrain.connected(water, new int[][] {{0, 1, 0}}, true, 99, 0, 1, 0).count());
        assertEquals(9, Terrain.connected(water, new int[][] {{0, 1, 0}}, true, 1, 0, 1, 0).count());
        assertEquals(0, Terrain.connected(water, new int[][] {{2, 1, 0}}, false, 99, 0, 1, 0).count());
        Terrain.Bits solid = new Terrain.Bits(b);
        for (int x = -5; x <= 5; x++) {
            for (int y = 0; y <= 6; y++) {
                for (int z = -5; z <= 5; z++) {
                    if (!(x == 0 && y == 3 && z == 0)) { // a closed bubble is not the outside
                        solid.set(x, y, z);
                    }
                }
            }
        }
        assertEquals(9 * 5 * 9 - 1, Terrain.inside(solid, 1).count());
        assertEquals(7 * 3 * 7 - 1, Terrain.inside(solid, 2).count());
    }
}
