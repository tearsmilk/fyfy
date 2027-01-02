package me.tearsmilk.systematic.trap;

import me.tearsmilk.systematic.util.Nbt;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a trap builds: blocks relative to the block at the user's feet. The built-in one is a hollow box; others come
 * from a Sponge schematic (.schem, as WorldEdit writes it, versions 1 to 3) or a structure file of the game (.nbt).
 * Air in the file means: leave that place alone. Pure data, no world.
 */
public record Shape(List<Cell> cells, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String source, Box frame) {

    /** A block of the shape: where, relative to the feet, and its block data as the game writes it. */
    public record Cell(int dx, int dy, int dz, String data) {}

    /** The largest a file may be along any side. */
    public static final int MOST = 64;
    private static final Set<String> NOTHING = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:structure_void");

    static Shape of(List<Cell> cells, String source) throws IOException {
        return of(cells, source, null);
    }

    /** @param frame the whole box of the file relative to the feet, air included; null = just around the blocks */
    static Shape of(List<Cell> cells, String source, Box frame) throws IOException {
        if (cells.isEmpty()) {
            throw new IOException("there is not one block in it, only air");
        }
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Cell c : cells) {
            lo[0] = Math.min(lo[0], c.dx);
            lo[1] = Math.min(lo[1], c.dy);
            lo[2] = Math.min(lo[2], c.dz);
            hi[0] = Math.max(hi[0], c.dx);
            hi[1] = Math.max(hi[1], c.dy);
            hi[2] = Math.max(hi[2], c.dz);
        }
        Box around = new Box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
        if (frame == null) {
            frame = around;
        } else {
            frame = new Box(Math.min(frame.minX(), lo[0]), Math.min(frame.minY(), lo[1]), Math.min(frame.minZ(), lo[2]),
                    Math.max(frame.maxX(), hi[0]), Math.max(frame.maxY(), hi[1]), Math.max(frame.maxZ(), hi[2]));
        }
        return new Shape(List.copyOf(cells), lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], source, frame);
    }

    /** The built-in hollow box: the floor under the feet, the user in the middle. */
    public static Shape box(int width, int height, String data) {
        List<Cell> out = new ArrayList<>();
        for (int[] b : Box.around(0, 0, 0, width, height).shell()) {
            out.add(new Cell(b[0], b[1], b[2], data));
        }
        try {
            return of(out, "built-in");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Where it stands for a user with his feet in this block. */
    public Box at(int x, int y, int z) {
        return new Box(x + minX, y + minY, z + minZ, x + maxX, y + maxY, z + maxZ);
    }

    /** The whole box of the file (air included) for a user with his feet in this block: what a carving trap takes. */
    public Box frameAt(int x, int y, int z) {
        return new Box(x + frame.minX(), y + frame.minY(), z + frame.minZ(), x + frame.maxX(), y + frame.maxY(), z + frame.maxZ());
    }

    /** The block data by place relative to the feet ({@link Box#key}); a place that is not in it is air. */
    public Map<Long, String> byPlace() {
        Map<Long, String> out = new HashMap<>();
        for (Cell c : cells) {
            out.put(Box.key(c.dx, c.dy, c.dz), c.data);
        }
        return out;
    }

    public int sizeX() {
        return maxX - minX + 1;
    }

    public int sizeY() {
        return maxY - minY + 1;
    }

    public int sizeZ() {
        return maxZ - minZ + 1;
    }

    // ---------------------------------------------------------------- files

    /** @param offset true: the user stands where the one who copied the schematic stood (when the file says it); false: in the middle */
    public static Shape load(File file, boolean offset) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            Map<String, Object> root = Nbt.read(in);
            String name = file.getName().toLowerCase(Locale.ROOT);
            return name.endsWith(".nbt") ? structure(root, file.getName()) : sponge(root, file.getName(), offset);
        }
    }

    /**
     * Sponge schematic, versions 1 to 3.
     *
     * @param offset true: the place of the one who copied it is where the user stands, when the file has it; otherwise
     *               (and always with false) the user stands in the middle, one block above the bottom layer
     */
    @SuppressWarnings("unchecked")
    static Shape sponge(Map<String, Object> root, String source, boolean offset) throws IOException {
        Map<String, Object> s = root.get("Schematic") instanceof Map<?, ?> inner ? (Map<String, Object>) inner : root;
        int version = num(s.get("Version"), 1);
        int w = num(s.get("Width"), -1) & 0xFFFF;
        int h = num(s.get("Height"), -1) & 0xFFFF;
        int l = num(s.get("Length"), -1) & 0xFFFF;
        if (w < 1 || h < 1 || l < 1 || !s.containsKey("Width")) {
            throw new IOException("not a Sponge schematic: no Width, Height and Length");
        }
        size(w, h, l);
        Map<String, Object> palette;
        Object data;
        if (s.get("Blocks") instanceof Map<?, ?> blocks) { // version 3
            palette = (Map<String, Object>) blocks.get("Palette");
            data = blocks.get("Data");
        } else {
            palette = (Map<String, Object>) s.get("Palette");
            data = s.get("BlockData");
        }
        if (palette == null || !(data instanceof byte[] bytes)) {
            throw new IOException("the schematic has no palette or no blocks");
        }
        Map<Integer, String> names = new HashMap<>();
        palette.forEach((k, v) -> names.put(num(v, -1), k));
        int[] origin = offset ? origin(s, version, w, l) : new int[] {w / 2, 1, l / 2};
        List<Cell> cells = new ArrayList<>();
        int pos = 0;
        int index = 0;
        int total = w * h * l;
        while (index < total) {
            int value = 0;
            int shift = 0;
            while (true) { // a varint
                if (pos >= bytes.length) {
                    throw new IOException("the block data ends too early");
                }
                int b = bytes[pos++];
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    break;
                }
                shift += 7;
                if (shift > 28) {
                    throw new IOException("a wrong number in the block data");
                }
            }
            String block = names.get(value);
            if (block == null) {
                throw new IOException("block number " + value + " is not in the palette");
            }
            if (!NOTHING.contains(base(block))) {
                int x = index % w;
                int z = (index / w) % l;
                int y = index / (w * l);
                cells.add(new Cell(x - origin[0], y - origin[1], z - origin[2], block));
            }
            index++;
        }
        return of(cells, source, new Box(-origin[0], -origin[1], -origin[2], w - 1 - origin[0], h - 1 - origin[1], l - 1 - origin[2]));
    }

    /** Where the feet of the user go, from the lowest corner of the file. */
    @SuppressWarnings("unchecked")
    private static int[] origin(Map<String, Object> s, int version, int w, int l) {
        if (s.get("Metadata") instanceof Map<?, ?> meta) {
            Map<String, Object> m = (Map<String, Object>) meta;
            if (m.containsKey("WEOffsetX")) { // WorldEdit: the lowest corner minus where he stood
                return new int[] {-num(m.get("WEOffsetX"), 0), -num(m.get("WEOffsetY"), 0), -num(m.get("WEOffsetZ"), 0)};
            }
        }
        if (version >= 3 && s.get("Offset") instanceof int[] o && o.length == 3) {
            return new int[] {-o[0], -o[1], -o[2]};
        }
        return new int[] {w / 2, 1, l / 2};
    }

    /** A structure file of the game: the middle of the bottom, the feet one block above it. */
    @SuppressWarnings("unchecked")
    static Shape structure(Map<String, Object> root, String source) throws IOException {
        if (!(root.get("size") instanceof List<?> size) || size.size() != 3 || !(root.get("blocks") instanceof List<?> blocks)) {
            throw new IOException("not a structure file: no size or no blocks");
        }
        int w = num(size.get(0), 0);
        int h = num(size.get(1), 0);
        int l = num(size.get(2), 0);
        size(w, h, l);
        Object p = root.get("palette");
        if (p == null && root.get("palettes") instanceof List<?> all && !all.isEmpty()) {
            p = all.get(0);
        }
        if (!(p instanceof List<?> palette)) {
            throw new IOException("the structure has no palette");
        }
        List<String> names = new ArrayList<>();
        for (Object o : palette) {
            Map<String, Object> e = (Map<String, Object>) o;
            String name = String.valueOf(e.get("Name"));
            if (e.get("Properties") instanceof Map<?, ?> props && !props.isEmpty()) {
                List<String> parts = new ArrayList<>();
                props.forEach((k, v) -> parts.add(k + "=" + v));
                name += "[" + String.join(",", parts) + "]";
            }
            names.add(name);
        }
        List<Cell> cells = new ArrayList<>();
        int ox = w / 2;
        int oz = l / 2;
        for (Object o : blocks) {
            Map<String, Object> b = (Map<String, Object>) o;
            int state = num(b.get("state"), -1);
            if (state < 0 || state >= names.size() || !(b.get("pos") instanceof List<?> pos) || pos.size() != 3) {
                throw new IOException("a block of the structure cannot be read");
            }
            String name = names.get(state);
            if (!NOTHING.contains(base(name))) {
                cells.add(new Cell(num(pos.get(0), 0) - ox, num(pos.get(1), 0) - 1, num(pos.get(2), 0) - oz, name));
            }
        }
        return of(cells, source, new Box(-ox, -1, -oz, w - 1 - ox, h - 2, l - 1 - oz));
    }

    private static void size(int w, int h, int l) throws IOException {
        if (w < 1 || h < 1 || l < 1 || w > MOST || h > MOST || l > MOST) {
            throw new IOException("it is " + w + "x" + h + "x" + l + ", each side must be from 1 to " + MOST);
        }
    }

    private static String base(String block) {
        int cut = block.indexOf('[');
        String name = (cut < 0 ? block : block.substring(0, cut)).toLowerCase(Locale.ROOT);
        return name.contains(":") ? name : "minecraft:" + name;
    }

    private static int num(Object o, int def) {
        return o instanceof Number n ? n.intValue() : def;
    }
}
