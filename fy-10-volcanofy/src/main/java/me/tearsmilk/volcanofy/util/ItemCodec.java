package me.tearsmilk.volcanofy.util;

import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Base64;

/** An item with everything on it as one line of text. */
public final class ItemCodec {

    private static Method toBytes;
    private static Method fromBytes;

    static {
        try { // Paper and its forks: the item exactly as the game stores it, readable by newer versions too
            toBytes = ItemStack.class.getMethod("serializeAsBytes");
            fromBytes = ItemStack.class.getMethod("deserializeBytes", byte[].class);
        } catch (NoSuchMethodException e) {
            toBytes = null;
        }
    }

    private ItemCodec() {}

    public static String write(ItemStack item) {
        try {
            if (toBytes != null) {
                return "nbt:" + Base64.getEncoder().encodeToString((byte[]) toBytes.invoke(item));
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes)) {
                out.writeObject(item);
            }
            return "bukkit:" + Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException("Could not store the item", e);
        }
    }

    /** @return the item, or null when this server cannot read it */
    public static ItemStack read(String text) {
        try {
            byte[] data = Base64.getDecoder().decode(text.substring(text.indexOf(':') + 1));
            if (text.startsWith("nbt:")) {
                return toBytes == null ? null : (ItemStack) fromBytes.invoke(null, (Object) data);
            }
            try (BukkitObjectInputStream in = new BukkitObjectInputStream(new ByteArrayInputStream(data))) {
                return (ItemStack) in.readObject();
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            return null;
        }
    }
}
