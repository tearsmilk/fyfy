package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.gui.Icons;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/**
 * How the storage menu looks: title, buttons, locked slots. Called on the viewer's thread each
 * time a page is drawn. {@link ChestMenu} only asks.
 */
public final class ChestLooks {

    private final ChestFyPlugin plugin;
    private final Icons icons;
    private volatile String[] row = new String[9];

    public ChestLooks(ChestFyPlugin plugin, Icons icons) {
        this.plugin = plugin;
        this.icons = icons;
    }

    /** menus.yml: chest.buttons.&lt;id&gt;.column (0-8) places a button into the bottom row. */
    public void load(YamlConfiguration yaml) {
        String[] buttons = new String[9];
        ConfigurationSection section = yaml.getConfigurationSection("chest.buttons");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                int column = section.getInt(id + ".column", -1);
                if (column < 0 || column > 8) {
                    continue;
                }
                if (buttons[column] != null) {
                    plugin.getLogger().warning("menus.yml: the buttons " + buttons[column] + " and " + id + " share column " + column);
                }
                buttons[column] = id;
            }
        }
        row = buttons;
    }

    /** The button id in this column of the bottom row, or null. */
    String button(int column) {
        return row[column];
    }

    /** Values every text of the menu may use. */
    private String[] values(Session s, int pages) {
        int capacity = plugin.slots().capacity(s.storage);
        int used = s.storage.used();
        return new String[] {"page", String.valueOf(s.page() + 1), "pages", String.valueOf(pages),
                "slots", String.valueOf(capacity), "used", String.valueOf(used),
                "free", String.valueOf(Math.max(0, capacity - used)), "player", s.storage.name(),
                "search", s.filterText(), "jump", String.valueOf(plugin.settings().jump), "price", price(s)};
    }

    /** Price of the next slot; empty when nothing can be bought. */
    private String price(Session s) {
        return plugin.purchases().price(s.storage, 1);
    }

    String title(Session s, int pages) {
        String key = s.filtered() ? "chest.title-search" : s.own ? "chest.title" : "chest.title-foreign";
        return icons.title(s.viewer, key, values(s, pages));
    }

    /** The icon, or null to hide the button now. */
    ItemStack buttonIcon(Session s, String button, int pages) {
        if (button.equals("previous") && s.page() == 0 || button.equals("next") && s.page() >= pages - 1) {
            return null;
        }
        if (button.equals("buy") && (!s.own || price(s).isEmpty())) {
            return null; // nothing for sale, or not one's own storage
        }
        String look = button.equals("search") && s.filtered() ? "search-active" : button;
        return icons.button(s.viewer, "chest", "buttons." + look, Material.PAPER, values(s, pages));
    }

    /**
     * A locked slot.
     *
     * @param slot storage slot from 0
     * @param next whether it is the first one to buy: the owner sees its price and what is missing
     */
    ItemStack locked(Session s, int slot, boolean next) {
        String price = next && s.own ? price(s) : "";
        if (price.isEmpty()) {
            return icons.button(s.viewer, "chest", "locked", Material.GRAY_STAINED_GLASS_PANE, "slot", String.valueOf(slot + 1), "price", "");
        }
        String missing = plugin.purchases().missing(s.viewer, s.storage);
        String status = plugin.messages().raw("gui.buy.status." + (missing.isEmpty() ? "ok" : "poor"), "").replace("{missing}", missing);
        return icons.button(s.viewer, "chest", "locked-next", Material.LIME_STAINED_GLASS_PANE, "slot", String.valueOf(slot + 1),
                "price", price, "status", status);
    }

    /** Empty places that are not slots; may be null. */
    ItemStack filler(Session s) {
        return icons.filler(s.viewer);
    }
}
