package me.tearsmilk.chestfy.storage;

import me.tearsmilk.chestfy.util.Disk;
import org.bukkit.Bukkit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * The file of one player: magic, format version, header, items, CRC32 of everything before it.
 * A file is written next to the old one, flushed to the disk and then swapped in at once.
 */
final class StorageCodec {

    private static final int MAGIC = 0x43465931; // CFY1
    /** 2: with the game version and the last purchase. */
    private static final int VERSION = 2;

    private StorageCodec() {}

    /** The version of the running game; it grows with every release. */
    @SuppressWarnings("deprecation") // there is no other way to ask
    static int game() {
        return Bukkit.getUnsafe().getDataVersion();
    }

    static void write(Path file, Storage.Snapshot s) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeInt(game());
        out.writeLong(s.owner.getMostSignificantBits());
        out.writeLong(s.owner.getLeastSignificantBits());
        out.writeUTF(s.name);
        out.writeInt(s.extra);
        out.writeInt(s.purchased);
        out.writeInt(s.permission);
        out.writeByte(s.imported.ordinal());
        out.writeLong(s.payment);
        out.writeInt(s.items.size());
        for (Map.Entry<Integer, Storage.Held> e : s.items.entrySet()) {
            ItemCodec item = e.getValue().bytes();
            out.writeInt(e.getKey());
            out.writeInt(e.getValue().item.getAmount());
            out.writeByte(item.kind);
            out.writeInt(item.data.length);
            out.write(item.data);
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray(), 0, bytes.size());
        out.writeLong(crc.getValue());

        Disk.replace(file, bytes.toByteArray());
    }

    /** Any doubt about the content is an exception: a half-read storage must never be used. */
    static Storage.Snapshot read(byte[] bytes, UUID owner) throws IOException {
        if (bytes.length < 16) {
            throw new IOException("the file is cut off (" + bytes.length + " bytes)");
        }
        CRC32 crc = new CRC32();
        crc.update(bytes, 0, bytes.length - 8);
        if (ByteBuffer.wrap(bytes).getLong(bytes.length - 8) != crc.getValue()) {
            throw new IOException("the checksum does not match");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes, 0, bytes.length - 8));
        if (in.readInt() != MAGIC) {
            throw new IOException("not a ChestFy file");
        }
        int version = in.readInt();
        if (version < 1 || version > VERSION) {
            throw new IOException("format " + version + " was written by a newer ChestFy");
        }
        int game = version < 2 ? 0 : in.readInt();
        UUID id = new UUID(in.readLong(), in.readLong());
        if (!id.equals(owner)) {
            throw new IOException("the file belongs to " + id);
        }
        String name = in.readUTF();
        int extra = in.readInt();
        int purchased = in.readInt();
        int permission = in.readInt();
        Storage.Import imported = Storage.Import.values()[in.readByte()];
        long payment = version < 2 ? 0L : in.readLong();
        TreeMap<Integer, Storage.Held> items = new TreeMap<>();
        for (int left = in.readInt(); left > 0; left--) {
            int slot = in.readInt();
            int amount = in.readInt();
            byte kind = in.readByte();
            byte[] data = new byte[in.readInt()];
            in.readFully(data);
            try {
                items.put(slot, new Storage.Held(ItemCodec.decode(kind, data, amount), new ItemCodec(kind, data)));
            } catch (IOException e) {
                throw new IOException("slot " + (slot + 1) + ": " + e.getMessage(), e);
            }
        }
        return new Storage.Snapshot(id, name, extra, purchased, permission, imported, payment, items, 0L, game);
    }
}
