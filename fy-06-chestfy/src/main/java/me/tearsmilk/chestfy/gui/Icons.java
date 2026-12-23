package me.tearsmilk.chestfy.gui;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.hook.Hooks;
import me.tearsmilk.chestfy.util.Compat;
import me.tearsmilk.chestfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Builds menu items. Looks come from menus.yml, texts from the language file (gui.<key>). */
public final class Icons {

    private final ChestFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Icons(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    /** menus.yml: sounds.&lt;id&gt; as "key volume pitch"; an empty text is silence. On the player's thread. */
    public void sound(Player player, String id) {
        String[] parts = yaml.getString("sounds." + id, "").trim().split("\\s+");
        try {
            Compat.sound(player, parts[0], parts.length > 1 ? Float.parseFloat(parts[1]) : 1F,
                    parts.length > 2 ? Float.parseFloat(parts[2]) : 1F);
        } catch (NumberFormatException e) {
            Compat.sound(player, parts[0], 1F, 1F);
        }
    }

    /** The text gui.&lt;path&gt; as an inventory title. */
    public String title(Player player, String path, String... values) {
        return Messages.format(player, plugin.messages().raw("gui." + path, path), values);
    }

    /** A menu whose title is gui.&lt;key&gt;.title, with a border of panes: &lt;key&gt;.frame and, in the corners, &lt;key&gt;.corner. */
    public Menu menu(Player player, String key, int rows, String... values) {
        Menu menu = new Menu(Bukkit.createInventory(null, rows * 9, title(player, key + ".title", values)));
        ItemStack side = pane(player, key + ".frame", Material.MAGENTA_STAINED_GLASS_PANE);
        ItemStack corner = pane(player, key + ".corner", Material.PURPLE_STAINED_GLASS_PANE);
        for (int slot = 0; side != null && slot < menu.size(); slot++) {
            boolean end = slot < 9 || slot >= menu.size() - 9;
            boolean edge = slot % 9 == 0 || slot % 9 == 8;
            if (end || edge) {
                menu.put(slot, end && edge ? corner : side, null);
            }
        }
        return menu;
    }

    /** Slots for a few icons inside the border, split evenly over the lines and centred. */
    public static int[] spread(int count, int line) {
        String columns = new String[] {"", "4", "35", "246", "1357", "23456", "123567", "1234567"}[count];
        int[] slots = new int[count];
        for (int i = 0; i < count; i++) {
            slots[i] = line * 9 + columns.charAt(i) - '0';
        }
        return slots;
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

    /** A head gets the face of the player. */
    public static ItemStack owned(ItemStack item, Player player) {
        if (item.getItemMeta() instanceof SkullMeta) {
            SkullMeta meta = (SkullMeta) item.getItemMeta();
            meta.setOwningPlayer(player);
            item.setItemMeta(meta);
        }
        return item;
    }

    public ItemStack filler(Player player) {
        return pane(player, "filler", Material.PURPLE_STAINED_GLASS_PANE);
    }

    /** Null when the owner wants a menu without panes, for a background of his own. */
    private ItemStack pane(Player player, String key, Material def) {
        if (!yaml.getBoolean("filler.enabled", true)) {
            return null;
        }
        ItemStack glass = look(key, def);
        text(glass, player, " ", new ArrayList<>());
        return glass;
    }

    private ItemStack look(String key, Material def) {
        ConfigurationSection s = yaml.getConfigurationSection(key);
        String ref = s == null ? "" : s.getString("item", "");
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (item == null) {
            Material m = Material.matchMaterial(ref);
            item = new ItemStack(m == null || !m.isItem() || m == Material.AIR ? def : m);
        }
        if (s != null) {
            ItemMeta meta = item.getItemMeta();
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

    private void text(ItemStack item, Player player, String name, List<String> lore, String... values) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, name, values));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            for (String part : several(line, values)) {
                out.add(Messages.format(player, part, values));
            }
        }
        meta.setLore(out);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
    }

    /** A value of several lines repeats the line it stands in. */
    private static List<String> several(String line, String... values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i + 1].indexOf('\n') >= 0 && line.contains("{" + values[i] + "}")) {
                List<String> parts = new ArrayList<>();
                for (String value : values[i + 1].split("\n")) {
                    parts.add(line.replace("{" + values[i] + "}", value));
                }
                return parts;
            }
        }
        return Collections.singletonList(line);
    }

    /** Look &lt;menu&gt;.&lt;button&gt; of menus.yml with the texts gui.&lt;menu&gt;.&lt;button&gt;.name and .lore. */
    public ItemStack button(Player player, String menu, String button, Material def, String... values) {
        String path = "gui." + menu + "." + button;
        ItemStack item = look(menu + "." + button, def);
        text(item, player, plugin.messages().raw(path + ".name", button), plugin.messages().rawList(path + ".lore"), values);
        return item;
    }
}
