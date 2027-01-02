package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.hook.Hooks;
import me.tearsmilk.kitfy.util.ItemCodec;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/** The items of a kit as they were at one time. It never changes: the log and the boxes of the players point into it. */
public final class Version {

    /** One item with its place. */
    public static final class Entry {
        /** 0-35 as in the inventory, 36-39 boots to helmet, 40 the off hand, -1 = anywhere. */
        public final int slot;
        /** "nbt:..." or "bukkit:...", "ref:nexo:id*3" for an item of another plugin, "?" = this server cannot make it. */
        final String code;
        private ItemStack item;

        Entry(int slot, String code) {
            this.slot = slot;
            this.code = code;
        }

        /** A copy with its full amount; null when it cannot be made (now). */
        public synchronized ItemStack item() {
            if (code.startsWith("ref:")) { // that plugin may load its items later, or change them
                int star = code.lastIndexOf('*');
                ItemStack custom = Hooks.item(code.substring(4, star));
                if (custom != null) {
                    custom.setAmount(Integer.parseInt(code.substring(star + 1)));
                }
                return custom;
            }
            if (item == null && !code.equals("?")) {
                item = ItemCodec.read(code);
                if (item != null && item.getType() == Material.AIR) {
                    item = null;
                }
            }
            return item == null ? null : item.clone();
        }
    }

    public final String hash;
    public final List<Entry> entries;

    private Version(String hash, List<Entry> entries) {
        this.hash = hash;
        this.entries = entries;
    }

    static String code(ItemStack item) {
        return item == null ? "?" : ItemCodec.write(item);
    }

    public static Version of(List<Entry> entries) {
        return new Version(hash(text(entries)), entries);
    }

    static String text(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        entries.forEach(e -> out.append(e.slot).append('\t').append(e.code).append('\n'));
        return out.toString();
    }

    String text() {
        return text(entries);
    }

    /** Null when it is not the text it was once. */
    static Version read(String hash, String text) {
        if (!hash(text).equals(hash)) {
            return null;
        }
        List<Entry> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) {
                out.add(new Entry(Integer.parseInt(line.substring(0, tab)), line.substring(tab + 1)));
            }
        }
        return new Version(hash, out);
    }

    public static String hash(String text) {
        try {
            byte[] sum = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                out.append(String.format("%02x", sum[i]));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
