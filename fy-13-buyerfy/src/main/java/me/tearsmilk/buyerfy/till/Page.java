package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.gui.Menu;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Draws the menu of a section: looks come from "menu" of its settings, texts from its language file. */
public final class Page {

    private final Files files;
    private final Menu menu;
    private final Player player;

    public Page(Files files, Menu menu, Player player) {
        this.files = files;
        this.menu = menu;
        this.player = player;
    }

    /** The frame: glass without a text on menu.NAME.slots. */
    public void panes(String name, Material usual) {
        ItemStack pane = own(name, usual);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            pane.setItemMeta(meta);
        }
        files.settings().getIntegerList("menu." + name + ".slots").forEach(slot -> menu.put(slot, pane, null));
    }

    private ItemStack own(String name, Material usual) {
        return icon(files.settings().getString("menu." + name + ".item", ""), usual);
    }

    public static ItemStack icon(String material, Material usual) {
        Material m = Material.matchMaterial(material);
        return new ItemStack(m == null || !m.isItem() ? usual : m);
    }

    /** With its place and its item from menu.NAME. */
    public void button(String name, int slot, Material usual, Menu.Click click, String... values) {
        button(name, slot, own(name, usual), click, values);
    }

    public void button(String name, int slot, ItemStack icon, Menu.Click click, String... values) {
        put(files.settings().getInt("menu." + name + ".slot", slot), name, icon, click, values);
    }

    /**
     * A value may have several lines. They are taken apart before the colours are made: a colour that goes on is not written
     * again, so the second line would have none, and the game shows that purple and slanted.
     */
    static String[] lines(String line, String... values) {
        String out = line;
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i + 1].indexOf('\n') >= 0) {
                out = out.replace("{" + values[i] + "}", values[i + 1]);
            }
        }
        return out.split("\n");
    }

    /** Texts: menu.NAME.name and menu.NAME.lore. A line that is nothing but {word} disappears when there is nothing to say. */
    public void put(int slot, String name, ItemStack icon, Menu.Click click, String... values) {
        List<String> lore = new ArrayList<>();
        for (String line : files.texts().rawList("menu." + name + ".lore")) {
            boolean empty = false;
            for (int i = 0; i + 1 < values.length; i += 2) {
                empty |= line.equals("{" + values[i] + "}") && values[i + 1].isEmpty();
            }
            if (!empty) {
                for (String one : lines(line, values)) {
                    lore.add(Messages.format(player, one, values));
                }
            }
        }
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            me.tearsmilk.buyerfy.util.Translate.name(meta, Messages.format(player, files.texts().raw("menu." + name + ".name", ""), values));
            me.tearsmilk.buyerfy.util.Translate.lore(meta, lore.isEmpty() ? Collections.<String>emptyList() : lore);
            meta.addItemFlags(ItemFlag.values());
            icon.setItemMeta(meta);
        }
        menu.put(slot, icon, click);
    }
}
