package me.tearsmilk.systematic.gui;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.chest.ChestBook;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/** /shtuka: what pebbles are. */
public final class PebbleMenus {

    private final SystematicPlugin plugin;

    public PebbleMenus(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    private Icons icons() {
        return plugin.icons();
    }

    private void button(Menu m, Player p, String menu, String name, int slot, Material item, Menu.Click click, String... values) {
        m.put(icons().slot(menu, name, slot), icons().button(p, menu, name, item, values), click);
    }

    /** Accents of the frame of the help: the middle of both sides and of the bottom. */
    private static final int[] ACCENTS = {18, 26, 39, 40, 41};
    private static final int[] CORNERS = {0, 8, 36};
    private static final int[] FRAME = {1, 2, 6, 7, 9, 17, 27, 35, 37, 38, 42, 43};

    /** What pebbles are, one icon for each question. */
    public void main(Player viewer) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "main"), 5, true, m -> {
            icons().fill(m, viewer, "filler", FRAME);
            icons().fill(m, viewer, "corner", CORNERS);
            icons().fill(m, viewer, "accent", ACCENTS);
            UUID id = viewer.getUniqueId();
            var settings = plugin.pebbles().settings();
            button(m, viewer, "main", "what", 4, Material.PLAYER_HEAD, null, "has", String.valueOf(plugin.pebbles().count(viewer)), "stored", String.valueOf(stored(id)), "place", place(id));
            button(m, viewer, "main", "chest", 13, Material.OXIDIZED_COPPER_CHEST, (p, t) -> craft(p), "count", String.valueOf(settings.getInt("chest.per-region", 8)));
            button(m, viewer, "main", "grief", 19, Material.TNT, null);
            button(m, viewer, "main", "value", 21, Material.MUSIC_DISC_5, null);
            button(m, viewer, "main", "find", 23, Material.CHEST, null);
            button(m, viewer, "main", "amethysts", 25, Material.AMETHYST_SHARD, null);
            button(m, viewer, "main", "earn", 31, Material.GOLD_INGOT, null);
            button(m, viewer, "main", "close", 44, Material.ARROW, (p, t) -> p.closeInventory());
        }));
    }

    /** In all his special chests. */
    private int stored(UUID id) {
        return plugin.pebbles().chests().top().stream().filter(x -> x.owner().equals(id)).mapToInt(ChestBook.Place::count).sum();
    }

    private String place(UUID id) {
        List<ChestBook.Place> top = plugin.pebbles().chests().top();
        for (int i = 0; i < top.size(); i++) {
            if (top.get(i).owner().equals(id)) {
                return String.valueOf(i + 1);
            }
        }
        return "-";
    }

    /** How the special chest is made. */
    private void craft(Player viewer) {
        plugin.menuListener().open(viewer, Menu.table(icons().title(viewer, "craft"), m -> {
            m.put(0, plugin.pebbles().chest().icon(), null);
            for (int slot : new int[] {2, 4, 6, 8}) {
                m.put(slot, plugin.pebbles().icon(1), null);
            }
            m.put(5, new ItemStack(Material.CHEST), null);
            m.put(9, icons().button(viewer, "common", "back", Material.ARROW), (p, t) -> main(p));
        }));
    }
}
