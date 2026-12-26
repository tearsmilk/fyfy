package me.tearsmilk.startyfy.axe;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * What stood in the world before one action, in the order of the work: pieces, each of one chunk. A piece is written
 * as soon as its blocks are changed, so after a crash the file holds everything that was changed and is still readable.
 */
public final class UndoLog {

    static final int MAGIC = 0x46594C31;

    /** The former blocks of one part of a chunk. */
    public static final class Piece {
        public final int cx;
        public final int cz;
        /** y * 256 + (z & 15) * 16 + (x & 15) */
        public int[] places = new int[256];
        public State[] states = new State[256];
        public int size;
        /** by index in places */
        public final Map<Integer, Nbt.Tag> tiles = new HashMap<>();

        public Piece(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        public void add(int x, int y, int z, State before, Nbt.Tag tile) {
            if (size == places.length) {
                places = java.util.Arrays.copyOf(places, size * 2);
                states = java.util.Arrays.copyOf(states, size * 2);
            }
            if (tile != null) {
                tiles.put(size, tile);
            }
            places[size] = y * 256 + (z & 15) * 16 + (x & 15);
            states[size++] = before;
        }

        public int x(int i) {
            return (cx << 4) + (places[i] & 15);
        }

        public int y(int i) {
            return places[i] >> 8;
        }

        public int z(int i) {
            return (cz << 4) + (places[i] >> 4 & 15);
        }
    }

    /** What the file says about itself. */
    public static final class Head {
        public UUID world;
        public String worldName;
        public String name;
        public long time;
    }

    private UndoLog() {}

    /** Not for several threads at once. */
    public static final class Writer implements Closeable {

        private final DataOutputStream out;
        private long blocks;

        public Writer(File file, Head head) throws IOException {
            File dir = file.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
                throw new IOException("Cannot make the folder " + dir);
            }
            out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)));
            out.writeInt(MAGIC);
            out.writeLong(head.world.getMostSignificantBits());
            out.writeLong(head.world.getLeastSignificantBits());
            out.writeUTF(head.worldName);
            out.writeUTF(head.name);
            out.writeLong(head.time);
            out.flush();
        }

        /** The piece is with the operating system when this returns. */
        public void write(Piece p) throws IOException {
            if (p.size == 0) {
                return;
            }
            byte[] body = pack(p);
            CRC32 sum = new CRC32();
            sum.update(body);
            out.writeInt(body.length);
            out.writeInt((int) sum.getValue());
            out.write(body);
            out.flush();
            blocks += p.size;
        }

        public long blocks() {
            return blocks;
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    private static byte[] pack(Piece p) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Deflater quick = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes, quick, 4096))) {
            Map<State, Integer> ids = new java.util.IdentityHashMap<>();
            List<State> palette = new ArrayList<>();
            for (int i = 0; i < p.size; i++) {
                State s = p.states[i];
                if (!ids.containsKey(s)) {
                    ids.put(s, palette.size());
                    palette.add(s);
                }
            }
            out.writeInt(p.cx);
            out.writeInt(p.cz);
            out.writeInt(palette.size());
            for (State s : palette) {
                out.writeUTF(s.text);
            }
            out.writeInt(p.size);
            int last = 0;
            for (int i = 0; i < p.size; i++) { // steps are small numbers and pack well
                out.writeInt(p.places[i] - last);
                last = p.places[i];
            }
            for (int i = 0; i < p.size; i++) {
                out.writeInt(ids.get(p.states[i]));
            }
            out.writeInt(p.tiles.size());
            for (Map.Entry<Integer, Nbt.Tag> e : p.tiles.entrySet()) {
                out.writeInt(e.getKey());
                byte[] b = Nbt.bytes(e.getValue());
                out.writeInt(b.length);
                out.write(b);
            }
        } finally {
            quick.end();
        }
        return bytes.toByteArray();
    }

    /** Reads piece by piece from the start; {@link #reversed} gives them from the end. */
    public static final class Reader implements Closeable {

        public final Head head = new Head();
        private final DataInputStream in;
        private final long length;
        private long read;

        public Reader(File file) throws IOException {
            in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)));
            length = file.length();
            try {
                if (in.readInt() != MAGIC) {
                    throw new IOException("Not an undo file: " + file.getName());
                }
                head.world = new UUID(in.readLong(), in.readLong());
                head.worldName = in.readUTF();
                head.name = in.readUTF();
                head.time = in.readLong();
            } catch (IOException e) {
                in.close();
                throw e;
            }
        }

        /** The next packed piece, or null at the end or where a crash cut the file. */
        byte[] raw() throws IOException {
            try {
                int n = in.readInt();
                int sum = in.readInt();
                if (n <= 0 || n > length - read) {
                    return null;
                }
                byte[] body = new byte[n];
                in.readFully(body);
                read += n + 8L;
                CRC32 real = new CRC32();
                real.update(body);
                return (int) real.getValue() == sum ? body : null;
            } catch (EOFException e) {
                return null;
            }
        }

        public Piece next() throws IOException {
            byte[] body = raw();
            return body == null ? null : unpack(body);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    /** All pieces, the last one first, still packed: unpack them one by one. */
    public static List<byte[]> reversed(Reader r) throws IOException {
        List<byte[]> all = new ArrayList<>();
        for (byte[] b; (b = r.raw()) != null; ) {
            all.add(b);
        }
        java.util.Collections.reverse(all);
        return all;
    }

    public static Piece unpack(byte[] body) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(body))))) {
            Piece p = new Piece(in.readInt(), in.readInt());
            State[] palette = new State[in.readInt()];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = State.of(in.readUTF());
            }
            p.size = in.readInt();
            p.places = new int[p.size];
            p.states = new State[p.size];
            int last = 0;
            for (int i = 0; i < p.size; i++) {
                p.places[i] = last += in.readInt();
            }
            for (int i = 0; i < p.size; i++) {
                p.states[i] = palette[in.readInt()];
            }
            int tiles = in.readInt();
            for (int i = 0; i < tiles; i++) {
                int at = in.readInt();
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                p.tiles.put(at, Nbt.read(b));
            }
            return p;
        }
    }
}
