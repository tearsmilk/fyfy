package me.tearsmilk.startyfy.axe;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The binary tag format of the game, read and written without the game.
 * Values: Byte, Short, Integer, Long, Float, Double, String, byte[], int[], long[], {@link Items list}, {@link Tag compound}.
 */
public final class Nbt {

    private static final int DEPTH = 256;

    private Nbt() {}

    /** A compound. */
    public static final class Tag extends LinkedHashMap<String, Object> {

        private static final long serialVersionUID = 1L;

        public Tag set(String key, Object value) {
            put(key, value);
            return this;
        }

        public int number(String key, int def) {
            Object v = get(key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }

        public boolean isNumber(String key) {
            return get(key) instanceof Number;
        }

        public String text(String key) {
            Object v = get(key);
            return v instanceof String ? (String) v : null;
        }

        /** The compound under this key, or null. */
        public Tag tag(String key) {
            Object v = get(key);
            return v instanceof Tag ? (Tag) v : null;
        }

        /** The compounds of the list under this key; empty when there is no such list. */
        public List<Tag> tags(String key) {
            Object v = get(key);
            if (!(v instanceof Items)) {
                return Collections.emptyList();
            }
            List<Tag> out = new ArrayList<>();
            for (Object o : (Items) v) {
                if (o instanceof Tag) {
                    out.add((Tag) o);
                }
            }
            return out;
        }

        /** A copy whose top level can be changed without touching this one. */
        public Tag copy() {
            Tag t = new Tag();
            t.putAll(this);
            return t;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Tag && java.util.Arrays.equals(bytes(this), bytes((Tag) o));
        }

        @Override
        public int hashCode() {
            return keySet().hashCode();
        }
    }

    /** A list; its element type is remembered, an empty list has 0. */
    public static final class Items extends ArrayList<Object> {

        private static final long serialVersionUID = 1L;
        final int type;

        public Items(int type) {
            this.type = type;
        }

        public static Items ofTags(List<Tag> tags) {
            Items i = new Items(10);
            i.addAll(tags);
            return i;
        }
    }

    /** @param max the most bytes to read: the data may come from a file somebody made to fill the memory */
    public static Tag read(DataInput in, long max) throws IOException {
        long[] left = {max};
        int type = in.readUnsignedByte();
        if (type != 10) {
            throw new IOException("Not a compound: " + type);
        }
        in.readUTF();
        return (Tag) value(in, 10, 0, left);
    }

    public static Tag read(byte[] data) {
        try {
            return read(new DataInputStream(new ByteArrayInputStream(data)), Long.MAX_VALUE);
        } catch (IOException e) {
            throw new IllegalArgumentException("Broken tag data", e);
        }
    }

    public static void write(Tag tag, String name, DataOutput out) throws IOException {
        out.writeByte(10);
        out.writeUTF(name);
        value(out, tag);
    }

    public static byte[] bytes(Tag tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            write(tag, "", new DataOutputStream(bytes));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }

    private static void spend(long[] left, long n) throws IOException {
        if (n < 0 || (left[0] -= n) < 0) {
            throw new IOException("Too much data");
        }
    }

    private static Object value(DataInput in, int type, int depth, long[] left) throws IOException {
        if (depth > DEPTH) {
            throw new IOException("Too deep");
        }
        spend(left, 8);
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: {
                int n = in.readInt();
                spend(left, n);
                byte[] b = new byte[n];
                in.readFully(b);
                return b;
            }
            case 8: {
                String s = in.readUTF();
                spend(left, s.length() * 2L);
                return s;
            }
            case 9: {
                int of = in.readUnsignedByte();
                int n = in.readInt();
                Items list = new Items(n <= 0 ? 0 : of);
                for (int i = 0; i < n; i++) {
                    list.add(value(in, of, depth + 1, left));
                }
                return list;
            }
            case 10: {
                Tag tag = new Tag();
                int of;
                while ((of = in.readUnsignedByte()) != 0) {
                    spend(left, 32);
                    String key = in.readUTF();
                    tag.put(key, value(in, of, depth + 1, left));
                }
                return tag;
            }
            case 11: {
                int n = in.readInt();
                spend(left, n * 4L);
                int[] a = new int[n];
                for (int i = 0; i < n; i++) {
                    a[i] = in.readInt();
                }
                return a;
            }
            case 12: {
                int n = in.readInt();
                spend(left, n * 8L);
                long[] a = new long[n];
                for (int i = 0; i < n; i++) {
                    a[i] = in.readLong();
                }
                return a;
            }
            default: throw new IOException("Unknown tag type " + type);
        }
    }

    private static int type(Object v) {
        if (v instanceof Byte) return 1;
        if (v instanceof Short) return 2;
        if (v instanceof Integer) return 3;
        if (v instanceof Long) return 4;
        if (v instanceof Float) return 5;
        if (v instanceof Double) return 6;
        if (v instanceof byte[]) return 7;
        if (v instanceof String) return 8;
        if (v instanceof Items) return 9;
        if (v instanceof Tag) return 10;
        if (v instanceof int[]) return 11;
        if (v instanceof long[]) return 12;
        throw new IllegalArgumentException("No tag type for " + v);
    }

    private static void value(DataOutput out, Object v) throws IOException {
        switch (type(v)) {
            case 1: out.writeByte((Byte) v); break;
            case 2: out.writeShort((Short) v); break;
            case 3: out.writeInt((Integer) v); break;
            case 4: out.writeLong((Long) v); break;
            case 5: out.writeFloat((Float) v); break;
            case 6: out.writeDouble((Double) v); break;
            case 7: out.writeInt(((byte[]) v).length); out.write((byte[]) v); break;
            case 8: out.writeUTF((String) v); break;
            case 9: {
                Items list = (Items) v;
                out.writeByte(list.isEmpty() ? 0 : list.type);
                out.writeInt(list.size());
                for (Object o : list) {
                    value(out, o);
                }
                break;
            }
            case 10: {
                for (Map.Entry<String, Object> e : ((Tag) v).entrySet()) {
                    out.writeByte(type(e.getValue()));
                    out.writeUTF(e.getKey());
                    value(out, e.getValue());
                }
                out.writeByte(0);
                break;
            }
            case 11: {
                out.writeInt(((int[]) v).length);
                for (int i : (int[]) v) {
                    out.writeInt(i);
                }
                break;
            }
            default: {
                out.writeInt(((long[]) v).length);
                for (long l : (long[]) v) {
                    out.writeLong(l);
                }
            }
        }
    }
}
