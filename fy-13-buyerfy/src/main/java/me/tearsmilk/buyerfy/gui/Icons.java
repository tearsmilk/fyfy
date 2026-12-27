package me.tearsmilk.buyerfy.gui;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.hook.Hooks;
import me.tearsmilk.buyerfy.util.Compat;
import me.tearsmilk.buyerfy.util.Messages;
import me.tearsmilk.buyerfy.util.Recent;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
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

    private final BuyerFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Icons(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** hide-vanilla-tooltip of menus.yml: the game's own extra lines of menu icons (bundle contents, disc songs...) are hidden. */
    private static volatile boolean hideVanilla = true;
    private static volatile java.util.logging.Logger log;

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
        hideVanilla = yaml.getBoolean("hide-vanilla-tooltip", true);
        log = plugin.getLogger();
    }

    public String title(Player player, String menu, String... values) {
        return Messages.format(player, plugin.messages().raw("gui." + menu + ".title", menu), values);
    }

    /** The item a config asks for: material, nexo:, oraxen: or itemsadder: id. */
    private static ItemStack custom(String ref, Material def) {
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        Material m = item != null || ref.isEmpty() ? null : Material.matchMaterial(ref);
        return item != null ? item : new ItemStack(m == null || !m.isItem() || m.isAir() ? def : m);
    }

    public ItemStack ref(String ref, Material def) {
        return custom(ref, def);
    }

    /** What the goods look like, one piece. */
    public ItemStack goods(Goods g) {
        if (!g.icon.isEmpty()) {
            return custom(g.icon, Material.PAPER);
        }
        if (g.item.toLowerCase(java.util.Locale.ROOT).startsWith("saved:")) {
            ItemStack item = plugin.saved().get(g.item.substring(6));
            return item == null ? new ItemStack(Material.PAPER) : item;
        }
        return custom(g.item, Material.PAPER);
    }

    /** @param kind filler or corner */
    public void fill(Menu menu, Player player, String kind, int... slots) {
        if (!yaml.getBoolean(kind + ".enabled", true)) {
            return;
        }
        Material def = kind.equals("corner") ? Material.LIGHT_BLUE_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE;
        ItemStack glass = text(look(kind, def), player, " ", Collections.emptyList());
        for (int slot : slots) {
            menu.put(slot, glass, null);
        }
    }

    /** Glass of menus.yml KEY (item, slots) on its slots; slots: when the file has none. */
    public void panes(Menu menu, Player player, String key, Material def, int... slots) {
        if (!yaml.getBoolean(key + ".enabled", true)) {
            return;
        }
        List<Integer> own = yaml.getIntegerList(key + ".slots");
        ItemStack glass = text(look(key, def), player, " ", Collections.emptyList());
        for (int slot : own.isEmpty() ? slots : own.stream().mapToInt(Integer::intValue).toArray()) {
            menu.put(slot, glass, null);
        }
    }

    /** Enchantment shine without the enchantment line. */
    public static ItemStack glow(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        Enchantment any = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
        if (meta != null && any != null) {
            meta.addEnchant(any, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** main.tiles of menus.yml: own places for the categories; empty = the plugin arranges them. */
    public int[] tiles() {
        return yaml.getIntegerList("main.tiles").stream().mapToInt(Integer::intValue).filter(i -> i >= 0 && i < 54).distinct().toArray();
    }

    public int slot(String menu, String button, int def) {
        return yaml.getInt(menu + "." + button + ".slot", def);
    }

    /** One text with its words filled in, raw: it goes into another one. */
    public String line(String path, String... values) {
        String text = plugin.messages().raw(path, "");
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    private ItemStack look(String key, Material def) {
        ConfigurationSection s = yaml.getConfigurationSection(key);
        ItemStack item = custom(s == null ? "" : s.getString("item", ""), def);
        ItemMeta meta = s == null ? null : item.getItemMeta();
        if (meta != null) {
            if (s.getInt("custom-model-data", 0) > 0) {
                meta.setCustomModelData(s.getInt("custom-model-data"));
            }
            if (!s.getString("item-model", "").isEmpty()) {
                Compat.itemModel(meta, s.getString("item-model", ""));
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    /** A line that is nothing but {word} disappears when there is nothing to say; one with several lines in it becomes several. */
    private static ItemStack text(ItemStack item, Player player, String name, List<String> lore, String... values) {
        String title = Messages.format(player, name, values);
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
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            known.setItemMeta(meta);
            if (hideVanilla) {
                me.tearsmilk.buyerfy.util.Tooltips.hide(known, log);
            }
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
