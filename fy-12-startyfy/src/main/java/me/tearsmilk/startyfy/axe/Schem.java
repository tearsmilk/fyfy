package me.tearsmilk.startyfy.axe;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Buildings in files. The format is the open .schem (versions 1, 2, 3 are read, 2 is written), so files can be
 * exchanged with other editors.
 */
public final class Schem {

    /** What came out of a file. */
    public static final class Loaded {
        public Clip clip;
        /** Blocks this server does not know; their places are left empty of any change. */
        public final TreeSet<String> unknown = new TreeSet<>();
        public int dataVersion;
    }

    /** Not a file we can read; the message is a key of the text: "format", "big". */
    public static final class Bad extends IOException {

        private static final long serialVersionUID = 1L;

        Bad(String message) {
            super(message);
        }
    }

    private Schem() {}

    public static void write(Clip c, int dataVersion, OutputStream to) throws IOException {
        if (c.width > 65535 || c.height > 65535 || c.length > 65535) {
            throw new Bad("big");
        }
        Nbt.Tag root = new Nbt.Tag();
        root.set("Version", 2).set("DataVersion", dataVersion);
        root.set("Metadata", new Nbt.Tag().set("WEOffsetX", c.offsetX).set("WEOffsetY", c.offsetY).set("WEOffsetZ", c.offsetZ));
        root.set("Width", (short) c.width).set("Height", (short) c.height).set("Length", (short) c.length);
        root.set("Offset", new int[] {c.offsetX, c.offsetY, c.offsetZ});
        Map<String, Integer> names = new LinkedHashMap<>();
        int[] ids = new int[c.palette().size()];
        boolean holes = false;
        for (int i = 0; i < c.volume() && !holes; i++) {
            holes = c.id(i) == Clip.NOTHING;
        }
        if (holes) { // the format has no "nothing here"; this block does nothing in the game and is read back as a hole
            names.put("minecraft:structure_void", 0);
        }
        for (int i = 1; i < ids.length; i++) {
            Integer id = names.get(c.palette().get(i).text);
            if (id == null) {
                id = names.size();
                names.put(c.palette().get(i).text, id);
            }
            ids[i] = id;
        }
        Nbt.Tag palette = new Nbt.Tag();
        palette.putAll(names);
        root.set("PaletteMax", names.size()).set("Palette", palette);
        ByteArrayOutputStream data = new ByteArrayOutputStream((int) c.volume());
        List<Nbt.Tag> tiles = new ArrayList<>();
        for (int y = 0; y < c.height; y++) {
            for (int z = 0; z < c.length; z++) {
                for (int x = 0; x < c.width; x++) {
                    int id = ids[c.id(c.index(x, y, z))];
                    while ((id & ~0x7F) != 0) {
                        data.write(id & 0x7F | 0x80);
                        id >>>= 7;
                    }
                    data.write(id);
                    Nbt.Tag t = c.tile(x, y, z);
                    if (t != null) {
                        Nbt.Tag out = t.copy();
                        String name = t.text("id");
                        out.remove("id");
                        out.set("Id", name == null ? "minecraft:unknown" : name).set("Pos", new int[] {x, y, z});
                        tiles.add(out);
                    }
                }
            }
        }
        root.set("BlockData", data.toByteArray()).set("BlockEntities", Nbt.Items.ofTags(tiles));
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(to)))) {
            Nbt.write(root, "Schematic", out);
        }
    }

    /** @param most how many blocks a building may have */
    public static Loaded read(InputStream from, long most, Function<String, State> find) throws IOException {
        Nbt.Tag root;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(from)))) {
            root = Nbt.read(in, most * 12 + (64 << 20));
        } catch (java.util.zip.ZipException | java.io.EOFException e) {
            throw new Bad("format");
        }
        if (root.tag("Schematic") != null) { // version 3 has one more level
            root = root.tag("Schematic");
        }
        int version = root.number("Version", 0);
        if (version < 1 || version > 3) {
            throw new Bad("format");
        }
        int w = root.number("Width", 0) & 0xFFFF;
        int h = root.number("Height", 0) & 0xFFFF;
        int l = root.number("Length", 0) & 0xFFFF;
        if ((long) w * h * l > most) {
            throw new Bad("big");
        }
        Nbt.Tag box = version == 3 ? root.tag("Blocks") : root;
        Object data = box == null ? null : box.get(version == 3 ? "Data" : "BlockData");
        Nbt.Tag names = box == null ? null : box.tag("Palette");
        if (names == null || !(data instanceof byte[]) || w * h * l == 0) {
            throw new Bad("format");
        }
        int[] offset = {0, 0, 0};
        Nbt.Tag meta = root.tag("Metadata");
        if (version < 3 && meta != null && meta.isNumber("WEOffsetX")) { // then "Offset" is a place in somebody's world
            offset = new int[] {meta.number("WEOffsetX", 0), meta.number("WEOffsetY", 0), meta.number("WEOffsetZ", 0)};
        } else if (root.get("Offset") instanceof int[] && ((int[]) root.get("Offset")).length == 3) {
            offset = (int[]) root.get("Offset");
        }
        Loaded out = new Loaded();
        out.dataVersion = root.number("DataVersion", 0);
        out.clip = new Clip(w, h, l, offset[0], offset[1], offset[2]);
        Map<Integer, State> palette = new java.util.HashMap<>();
        for (Map.Entry<String, Object> e : names.entrySet()) {
            if (!(e.getValue() instanceof Number)) {
                throw new Bad("format");
            }
            State s = null;
            if (!e.getKey().equals("minecraft:structure_void")) {
                s = find.apply(e.getKey());
                if (s == null) {
                    out.unknown.add(e.getKey().replaceAll("\\[.*", "").replace("minecraft:", ""));
                }
            }
            palette.put(((Number) e.getValue()).intValue(), s);
        }
        byte[] bytes = (byte[]) data;
        int at = 0;
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    int id = 0;
                    int shift = 0;
                    do {
                        if (at >= bytes.length || shift > 28) {
                            throw new Bad("format");
                        }
                        id |= (bytes[at] & 0x7F) << shift;
                        shift += 7;
                    } while ((bytes[at++] & 0x80) != 0);
                    if (!palette.containsKey(id)) {
                        throw new Bad("format");
                    }
                    out.clip.set(x, y, z, palette.get(id), null);
                }
            }
        }
        for (Nbt.Tag t : box.tags(version == 1 ? "TileEntities" : "BlockEntities")) {
            Object pos = t.get("Pos");
            if (!(pos instanceof int[]) || ((int[]) pos).length != 3) {
                continue;
            }
            int[] p = (int[]) pos;
            if (p[0] < 0 || p[1] < 0 || p[2] < 0 || p[0] >= w || p[1] >= h || p[2] >= l) {
                continue;
            }
            Nbt.Tag tile = version == 3 ? t.tag("Data") == null ? new Nbt.Tag() : t.tag("Data").copy() : t.copy();
            tile.remove("Pos");
            tile.remove("Id");
            tile.remove("ContentVersion");
            if (t.text("Id") != null) {
                tile.set("id", t.text("Id"));
            }
            State s = out.clip.get(p[0], p[1], p[2]);
            if (s != null) {
                out.clip.set(p[0], p[1], p[2], s, tile);
            }
        }
        return out;
    }
}
