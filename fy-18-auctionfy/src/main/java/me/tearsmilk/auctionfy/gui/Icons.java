package me.tearsmilk.auctionfy.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.util.Hooks;
import me.tearsmilk.auctionfy.util.Messages;
import me.tearsmilk.auctionfy.util.Recent;
import me.tearsmilk.auctionfy.util.Texts;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Builds menu items. Looks come from menus.yml, texts from the language file (gui.MENU.BUTTON). */
public final class Icons {

    private static final Recent<List<Object>, ItemStack> DONE = new Recent<>(2000);

    private final AuctionFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Icons(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public String title(Player player, String menu, String... values) {
        return Messages.format(player, plugin.messages().raw("gui." + menu + ".title", menu), values);
    }

    /** The item a config asks for: material, head:BASE64, nexo:, oraxen: or itemsadder: id. */
    private ItemStack ref(String ref, Material def) {
        if (ref.startsWith("head:")) {
            return Texts.head(ref.substring(5).trim());
        }
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (item != null) {
            return item;
        }
        for (String one : ref.split("\\|")) { // the first one this version of the game has
            Material m = one.trim().isEmpty() ? null : Material.matchMaterial(one.trim());
            if (m != null && m.isItem() && !m.isAir()) {
                return new ItemStack(m);
            }
        }
        return new ItemStack(def);
    }

    /** Glass around the menu: corners, the top and the bottom, the sides. */
    public void frame(Menu menu, Player player) {
        int last = menu.size() - 9;
        for (int i = 0; i < menu.size(); i++) {
            int column = i % 9;
            boolean edge = i < 9 || i >= last;
            boolean side = column == 0 || column == 8;
            if (edge || side) {
                String kind = edge && side ? "corner" : edge ? "filler" : "side";
                if (yaml.getBoolean(kind + ".enabled", true)) {
                    menu.put(i, text(look(kind, Material.LIGHT_GRAY_STAINED_GLASS_PANE), player, " ", Collections.emptyList()), null);
                }
            }
        }
    }

    /** Plain glass from menus.yml at MENU.BUTTON.slots, without a tooltip text. */
    public void glass(Menu menu, Player player, String menuName, String button, Material def) {
        ItemStack glass = text(look(menuName + "." + button, def), player, " ", Collections.emptyList());
        for (int slot : slots(menuName + "." + button + ".slots")) {
            if (slot >= 0 && slot < menu.size()) {
                menu.put(slot, glass.clone(), null);
            }
        }
    }

    /** Glass at every place from this one on that has nothing yet: put the buttons after it. */
    public void rest(Menu menu, Player player, String menuName, String button, Material def, int from) {
        ItemStack glass = text(look(menuName + "." + button, def), player, " ", Collections.emptyList());
        for (int i = from; i < menu.size(); i++) {
            menu.put(i, glass, null);
        }
    }

    /** A list from the texts, each line with its words filled in, raw. */
    public List<String> lines(String path, String... values) {
        List<String> out = new ArrayList<>();
        for (String l : plugin.messages().rawList(path)) {
            String line = Messages.plurals(l, values);
            for (int i = 0; i + 1 < values.length; i += 2) {
                line = line.replace("{" + values[i] + "}", values[i + 1]);
            }
            out.add(line);
        }
        return out;
    }

    public List<Integer> slots(String path) {
        return yaml.getIntegerList(path);
    }

    /** Whole numbers from 1. */
    public List<Long> sums(String path) {
        return yaml.getLongList(path).stream().filter(n -> n > 0).toList();
    }

    /** One of a row of buttons that do the same with another number: MENU.BUTTON.items. */
    public ItemStack nth(int n, String menu, String button, Material def) {
        List<String> all = yaml.getStringList(menu + "." + button + ".items");
        return all.isEmpty() ? look(menu + "." + button, def) : ref(all.get(Math.min(n, all.size() - 1)), def);
    }

    /** What menus.yml says, and this one when that is "head". */
    public ItemStack or(String menu, String button, ItemStack head) {
        return yaml.getString(menu + "." + button + ".item", "head").equals("head") ? head : look(menu + "." + button, Material.PLAYER_HEAD);
    }

    public int slot(String menu, String button, int def) {
        return yaml.getInt(menu + "." + button + ".slot", def);
    }

    /** One text with its words filled in, raw: it goes into another one. */
    public String line(String path, String... values) {
        String text = Messages.plurals(plugin.messages().raw(path, ""), values);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    private ItemStack look(String key, Material def) {
        ConfigurationSection s = yaml.getConfigurationSection(key);
        ItemStack item = ref(s == null ? "" : s.getString("item", ""), def);
        ItemMeta meta = s == null ? null : item.getItemMeta();
        if (meta != null) {
            if (s.getInt("custom-model-data", 0) > 0) {
                meta.setCustomModelData(s.getInt("custom-model-data"));
            }
            if (!s.getString("item-model", "").isEmpty()) {
                meta.setItemModel(NamespacedKey.fromString(s.getString("item-model", ""))); // null = the usual look
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Lore with its words filled in, as {@link #item} does it. */
    public static List<String> lines(OfflinePlayer player, List<String> lore, String... values) {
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

    /** A line that is nothing but {word} disappears when there is nothing to say; one with several lines in it becomes several. */
    private static ItemStack text(ItemStack item, Player player, String name, List<String> lore, String... values) {
        String title = Messages.format(player, name, values);
        List<String> out = lines(player, lore, values);
        // most icons look as they did a second ago, and writing texts into an item is the most expensive part
        List<Object> key = Arrays.asList(item, title, out);
        ItemStack known = DONE.get(key);
        if (known == null) {
            known = item.clone();
            ItemMeta meta = known.getItemMeta();
            if (meta == null) {
                return item;
            }
            meta.setDisplayName(title);
            meta.setLore(out);
            meta.addItemFlags(ItemFlag.values()); // only our own words
            known.setItemMeta(meta);
            known.unsetData(DataComponentTypes.JUKEBOX_PLAYABLE); // a disc would say which song it is
            DONE.put(key, known);
        }
        return known.clone();
    }

    /** A button: MENU.BUTTON in menus.yml, gui.MENU.BUTTON in the texts; both fall back to "common". */
    public ItemStack button(Player player, String menu, String button, Material def, String... values) {
        String key = yaml.isConfigurationSection(menu + "." + button) ? menu + "." + button : "common." + button;
        return item(look(key, def), player, menu, button, values);
    }

    public ItemStack item(ItemStack base, Player player, String menu, String button, String... values) {
        String path = plugin.messages().raw("gui." + menu + "." + button + ".name", null) != null ? "gui." + menu + "." + button : "gui.common." + button;
        return text(base, player, plugin.messages().raw(path + ".name", button), plugin.messages().rawList(path + ".lore"), values);
    }
}
