package me.tearsmilk.chestfy.storage;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Map;

/**
 * One item as bytes. Paper and its forks write their native format, which carries the game
 * version and is upgraded by the game itself; plain Spigot has only Bukkit serialization, and
 * up to 1.20.4 the native bytes are kept next to it for a later move to Paper.
 * The kind is stored with every item, so a server can move from Spigot to Paper freely.
 * The amount is kept apart: the native format refuses stacks above the vanilla limit.
 */
final class ItemCodec {

    static final byte NATIVE = 1;
    static final byte BUKKIT = 2;
    /** Written by an old Spigot: the length of the native bytes, they for Paper, then the Bukkit ones for Spigot itself. */
    static final byte BOTH = 3;

    private static Method write;
    private static Method read;

    static {
        try {
            read = ItemStack.class.getMethod("deserializeBytes", byte[].class);
            write = ItemStack.class.getMethod("serializeAsBytes");
        } catch (NoSuchMethodException ignored) {
            // Spigot
        }
    }

    final byte kind;
    final byte[] data;

    ItemCodec(byte kind, byte[] data) {
        this.kind = kind;
        this.data = data;
    }

    static ItemCodec encode(ItemStack item) throws IOException {
        ItemStack one = item.clone();
        one.setAmount(1);
        if (write != null) {
            try {
                return new ItemCodec(NATIVE, (byte[]) write.invoke(one));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // an item the native format refuses: the other one below still keeps it
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes)) {
            out.writeObject(one);
        } catch (RuntimeException e) {
            throw new IOException("cannot store " + item.getType() + ": " + e, e);
        }
        byte[] nbt = write == null ? nbt(one) : null;
        if (nbt == null) {
            return new ItemCodec(BUKKIT, bytes.toByteArray());
        }
        ByteBuffer both = ByteBuffer.allocate(4 + nbt.length + bytes.size());
        both.putInt(nbt.length).put(nbt).put(bytes.toByteArray());
        return new ItemCodec(BOTH, both.array());
    }

    static ItemStack decode(byte kind, byte[] data, int amount) throws IOException {
        ItemStack item;
        if (kind == BOTH) {
            int end = 4 + ByteBuffer.wrap(data).getInt();
            return read != null ? decode(NATIVE, Arrays.copyOfRange(data, 4, end), amount)
                    : decode(BUKKIT, Arrays.copyOfRange(data, end, data.length), amount);
        }
        try {
            if (kind == NATIVE) {
                if (read == null) {
                    throw new IOException("the item was written by Paper, this server cannot read it");
                }
                item = (ItemStack) read.invoke(null, (Object) data);
            } else if (kind == BUKKIT) {
                try (BukkitObjectInputStream in = new BukkitInput(data)) {
                    item = (ItemStack) in.readObject();
                }
            } else {
                throw new IOException("unknown item format " + kind);
            }
        } catch (InvocationTargetException e) {
            throw new IOException("unreadable item: " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            throw new IOException("unreadable item: " + e, e);
        }
        if (item == null || item.getType().isAir()) { // an unknown item turns into air without an error
            throw new IOException("unreadable item: this server does not know it");
        }
        item.setAmount(amount);
        return item;
    }

    /**
     * Bukkit's own format does not get through the 1.20.5 update: boxes come out with other contents, books
     * empty, heads and leather without their look, and nobody is told. Such an item is refused instead.
     */
    private static final class BukkitInput extends BukkitObjectInputStream {

        private static final int COMPONENTS = 3837; // data version of 1.20.5

        BukkitInput(byte[] data) throws IOException {
            super(new ByteArrayInputStream(data));
        }

        @Override
        protected Object resolveObject(Object object) throws IOException {
            if (object != null && object.getClass().getName().startsWith("org.bukkit.util.io.") && losesData(object)) {
                throw new IOException("written before 1.20.5 by a server without the item format of Paper,"
                        + " here its data would be lost; go back to the old version or use Paper");
            }
            return super.resolveObject(object);
        }

        private static boolean losesData(Object wrapper) {
            try {
                Field field = wrapper.getClass().getDeclaredField("map");
                field.setAccessible(true);
                Map<?, ?> item = (Map<?, ?>) field.get(wrapper);
                Object version = item.get("v");
                return item.containsKey("meta") && version instanceof Number && ((Number) version).intValue() < COMPONENTS
                        && StorageCodec.game() >= COMPONENTS;
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;
            }
        }
    }

    /**
     * What serializeAsBytes of Paper does, for a plain Spigot up to 1.20.4. The names in there change with
     * every version, the signatures do not. Newer versions have no such method, null then.
     */
    private static byte[] nbt(ItemStack item) {
        try {
            Method copy = Class.forName(Bukkit.getServer().getClass().getPackage().getName() + ".inventory.CraftItemStack")
                    .getMethod("asNMSCopy", ItemStack.class);
            Object handle = copy.invoke(null, item);
            Class<?> tagType = null;
            Object tag = null;
            for (Method m : copy.getReturnType().getMethods()) {
                if (m.getParameterCount() == 1 && m.getReturnType() == m.getParameterTypes()[0]
                        && m.getReturnType().getSimpleName().equals("NBTTagCompound")) {
                    tagType = m.getReturnType();
                    tag = m.invoke(handle, tagType.getConstructor().newInstance());
                    break;
                }
            }
            if (tag == null) {
                return null;
            }
            method(tagType, String.class, int.class).invoke(tag, "DataVersion", StorageCodec.game());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            method(Class.forName(tagType.getPackage().getName() + ".NBTCompressedStreamTools"), tagType, OutputStream.class)
                    .invoke(null, tag, bytes);
            return bytes.toByteArray();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Method method(Class<?> type, Class<?>... parameters) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getReturnType() == void.class && Arrays.equals(m.getParameterTypes(), parameters)) {
                return m;
            }
        }
        throw new NoSuchMethodException(type.getName());
    }
}
