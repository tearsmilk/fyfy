package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.util.Messages;
import me.tearsmilk.enchantfy.util.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** How our menus look: the frame and the items with texts from gui.* of the language file. */
final class Look {

    private Look() {}

    /** Red glass in the four corners, light grey glass around the rest of the edge. */
    static void frame(Menu menu) {
        ItemStack corner = glass(Material.RED_STAINED_GLASS_PANE);
        ItemStack ring = glass(Material.LIGHT_GRAY_STAINED_GLASS_PANE);
        for (int slot : ring(menu.size())) {
            menu.put(slot, isCorner(slot, menu.size()) ? corner.clone() : ring.clone(), null);
        }
    }

    /** The places of the edge of a chest menu. */
    static List<Integer> ring(int size) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            int column = i % 9;
            if (i < 9 || i >= size - 9 || column == 0 || column == 8) {
                out.add(i);
            }
        }
        return out;
    }

    static boolean isCorner(int slot, int size) {
        return slot == 0 || slot == 8 || slot == size - 9 || slot == size - 1;
    }

    /** Columns 1..7 for n things in a row of seven, in the middle and even. */
    static int[] columns(int n) {
        return switch (Math.max(0, Math.min(7, n))) {
            case 0 -> new int[0];
            case 1 -> new int[] {4};
            case 2 -> new int[] {3, 5};
            case 3 -> new int[] {2, 4, 6};
            case 4 -> new int[] {1, 3, 5, 7};
            case 5 -> new int[] {2, 3, 4, 5, 6};
            case 6 -> new int[] {1, 2, 3, 5, 6, 7};
            default -> new int[] {1, 2, 3, 4, 5, 6, 7};
        };
    }

    /** Places for n things on rows from this one on, seven a row, each row in the middle. */
    static List<Integer> centered(int n, int firstRow) {
        List<Integer> out = new ArrayList<>();
        for (int row = firstRow; n > 0; row++) {
            int here = Math.min(7, n);
            for (int c : columns(here)) {
                out.add(row * 9 + c);
            }
            n -= here;
        }
        return out;
    }

    private static ItemStack glass(Material m) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> {
            meta.setHideTooltip(true);
            meta.addItemFlags(ItemFlag.values());
        });
        return item;
    }

    /**
     * Lore lines with their words filled in and parsed. A line that is nothing but {word} becomes the lines of that value
     * (split at \n), or nothing when the value is empty.
     */
    static List<String> lines(OfflinePlayer player, List<String> lore, String... values) {
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            String word = line.matches("\\{[a-z-]+}") ? line.substring(1, line.length() - 1) : null;
            String all = null;
            for (int i = 0; word != null && i + 1 < values.length; i += 2) {
                all = values[i].equals(word) ? values[i + 1] : all;
            }
            if (all == null) {
                out.add(Messages.format(player, line, values));
            } else if (!all.isEmpty()) {
                for (String part : all.split("\n")) {
                    out.add(Messages.format(player, part, values));
                }
            }
        }
        return out;
    }

    /** A raw text with its words filled in, still raw: it goes into another text. */
    static String fill(String raw, String... values) {
        String text = Messages.plurals(raw, values);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    /** An item with a parsed name and lore; flags hide what the game would add. */
    static ItemStack item(ItemStack base, String name, List<String> lore, boolean glint) {
        ItemStack item = base.clone();
        item.editMeta(meta -> {
            meta.customName(Texts.line(name));
            List<Component> l = new ArrayList<>();
            for (String s : lore) {
                l.add(Texts.line(s));
            }
            meta.lore(l);
            meta.addItemFlags(ItemFlag.values());
            if (glint) {
                meta.setEnchantmentGlintOverride(true);
            }
        });
        return item;
    }

    /** The button gui.PATH (name and lore) of the texts. */
    static ItemStack button(Messages m, Player player, Material material, String path, boolean glint, String... values) {
        return item(new ItemStack(material), Messages.format(player, fill(m.raw("gui." + path + ".name", path), values), values),
                lines(player, m.rawList("gui." + path + ".lore"), values), glint);
    }
}
