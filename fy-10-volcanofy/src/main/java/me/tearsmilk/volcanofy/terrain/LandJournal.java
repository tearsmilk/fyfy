package me.tearsmilk.volcanofy.terrain;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * What stood in the place of a mountain: every changed block with its complete state. Written to
 * land/ID.vol before the first block changes.
 * <p>
 * Layout: "VOLC", version, the server run that last put the land back (0 = the mountain may be in the world),
 * length and CRC32 of the rest, then the rest packed with gzip. The run is updated in place, the rest never changes.
 */
final class LandJournal {

    private static final int MAGIC = 0x564F4C43;
    private static final int VERSION = 1;
    private static final int RUN_AT = 8;
    /** Instead of a state: this cell is not touched after all. */
    static final char SKIP = 0xFFFF;

    final String id;
    final String world;
    final UUID worldId;
    final int baseX;
    final int baseY;
    final int baseZ;
    /** States as text: "minecraft:grass_block[snowy=false]". */
    final List<String> states;
    /** Relative to the base. */
    final short[] x;
    final short[] y;
    final short[] z;
    final char[] original;
    /** Cells of every chunk, the lowest first. The key is {@link #chunk}. */
    final Map<Long, int[]> chunks = new LinkedHashMap<>();
    /** Start time of the server run that put the land back, 0 = the mountain may be in the world. */
    volatile long restoredIn;

    LandJournal(String id, String world, UUID worldId, int baseX, int baseY, int baseZ, List<String> states, short[] x, short[] y, short[] z,
                char[] original) {
        this.id = id;
        this.world = world;
        this.worldId = worldId;
        this.baseX = baseX;
        this.baseY = baseY;
        this.baseZ = baseZ;
        this.states = states;
        this.x = x;
        this.y = y;
        this.z = z;
        this.original = original;
        Map<Long, List<Integer>> lists = new LinkedHashMap<>();
        for (int i = 0; i < x.length; i++) {
            lists.computeIfAbsent(chunk(baseX + x[i] >> 4, baseZ + z[i] >> 4), k -> new ArrayList<>()).add(i);
        }
        lists.forEach((key, list) -> {
            list.sort((a, b) -> Integer.compare(y[a], y[b]));
            chunks.put(key, list.stream().mapToInt(Integer::intValue).toArray());
        });
    }

    static long chunk(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    static int chunkX(long key) {
        return (int) (key >> 32);
    }

    static int chunkZ(long key) {
        return (int) key;
    }

    byte[] bytes() throws IOException {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(packed))) {
            out.writeUTF(id);
            out.writeUTF(world);
            out.writeLong(worldId.getMostSignificantBits());
            out.writeLong(worldId.getLeastSignificantBits());
            out.writeInt(baseX);
            out.writeInt(baseY);
            out.writeInt(baseZ);
            out.writeInt(states.size());
            for (String s : states) {
                out.writeUTF(s);
            }
            out.writeInt(x.length);
            for (int i = 0; i < x.length; i++) {
                out.writeShort(x[i]);
                out.writeShort(y[i]);
                out.writeShort(z[i]);
                out.writeChar(original[i]);
            }
        }
        CRC32 crc = new CRC32();
        crc.update(packed.toByteArray());
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(all);
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeLong(restoredIn);
        out.writeInt(packed.size());
        out.writeLong(crc.getValue());
        packed.writeTo(out);
        return all.toByteArray();
    }

    static LandJournal read(File file) throws IOException {
        return read(Files.readAllBytes(file.toPath()));
    }

    static LandJournal read(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readInt() != MAGIC) {
            throw new IOException("not a land file");
        }
        int version = in.readInt();
        if (version != VERSION) {
            throw new IOException("written by another version (" + version + ")");
        }
        long run = in.readLong();
        int length = in.readInt();
        long sum = in.readLong();
        if (length != in.available()) {
            throw new IOException("the file is cut");
        }
        byte[] packed = new byte[length];
        in.readFully(packed);
        CRC32 crc = new CRC32();
        crc.update(packed);
        if (crc.getValue() != sum) {
            throw new IOException("the file is damaged");
        }
        try (DataInputStream d = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(packed))))) {
            String id = d.readUTF();
            String world = d.readUTF();
            UUID uuid = new UUID(d.readLong(), d.readLong());
            int bx = d.readInt();
            int by = d.readInt();
            int bz = d.readInt();
            String[] states = new String[d.readInt()];
            for (int i = 0; i < states.length; i++) {
                states[i] = d.readUTF();
            }
            int n = d.readInt();
            short[] x = new short[n];
            short[] y = new short[n];
            short[] z = new short[n];
            char[] original = new char[n];
            for (int i = 0; i < n; i++) {
                x[i] = d.readShort();
                y[i] = d.readShort();
                z[i] = d.readShort();
                original[i] = d.readChar();
                if (original[i] >= states.length && original[i] != SKIP) {
                    throw new IOException("the file is damaged");
                }
            }
            List<String> list = new ArrayList<>();
            Collections.addAll(list, states);
            LandJournal j = new LandJournal(id, world, uuid, bx, by, bz, list, x, y, z, original);
            j.restoredIn = run;
            return j;
        }
    }

    /** After a crash there is either the whole file or none. Returns when it is on the disk. */
    void save(File file) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes());
            out.getFD().sync();
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Note in the file which server run has put the land back. */
    static void stamp(File file, long run) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
            f.seek(RUN_AT);
            f.write(java.nio.ByteBuffer.allocate(8).putLong(run).array());
        }
    }
}
