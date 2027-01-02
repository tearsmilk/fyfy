package me.tearsmilk.systematic.util;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads the binary NBT of schematic and structure files, gzipped or not. Compounds become maps, lists become lists,
 * numbers their boxes, arrays byte[], int[] and long[].
 */
public final class Nbt {

    private static final int DEPTH = 64;

    private Nbt() {}

    /** @return the root compound (its name is dropped) */
    public static Map<String, Object> read(InputStream raw) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw);
        in.mark(2);
        int a = in.read();
        int b = in.read();
        in.reset();
        DataInputStream data = new DataInputStream(a == 0x1f && b == 0x8b ? new BufferedInputStream(new GZIPInputStream(in)) : in);
        int type = data.readUnsignedByte();
        if (type != 10) {
            throw new IOException("not an NBT file: the root is no compound");
        }
        data.readUTF();
        return compound(data, 0);
    }

    private static Map<String, Object> compound(DataInputStream in, int depth) throws IOException {
        if (depth > DEPTH) {
            throw new IOException("NBT nested too deep");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        while (true) {
            int type = in.readUnsignedByte();
            if (type == 0) {
                return out;
            }
            String name = utf(in);
            out.put(name, value(in, type, depth + 1));
        }
    }

    private static String utf(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        byte[] b = new byte[n];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8); // close to the modified UTF-8 of Java, enough for names of blocks
    }

    private static int length(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 64 * 1024 * 1024) {
            throw new IOException("NBT array of a wrong length: " + n);
        }
        return n;
    }

    private static Object value(DataInputStream in, int type, int depth) throws IOException {
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: {
                byte[] b = new byte[length(in)];
                in.readFully(b);
                return b;
            }
            case 8: return utf(in);
            case 9: {
                int inner = in.readUnsignedByte();
                int n = length(in);
                List<Object> out = new ArrayList<>(Math.min(n, 4096));
                for (int i = 0; i < n; i++) {
                    out.add(value(in, inner, depth + 1));
                }
                return out;
            }
            case 10: return compound(in, depth);
            case 11: {
                int[] v = new int[length(in)];
                for (int i = 0; i < v.length; i++) {
                    v[i] = in.readInt();
                }
                return v;
            }
            case 12: {
                long[] v = new long[length(in)];
                for (int i = 0; i < v.length; i++) {
                    v[i] = in.readLong();
                }
                return v;
            }
            default: throw new IOException("unknown NBT type " + type);
        }
    }
}
