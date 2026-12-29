package me.tearsmilk.systematic.title;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.gui.Icons;
import me.tearsmilk.systematic.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /tituls: his collection. */
public final class TitleMenu {

    private static final int[] CORNERS = {0, 8, 45, 53};
    private static final int[] FRAME = {1, 2, 3, 4, 5, 6, 7, 9, 17, 18, 26, 27, 35, 36, 44, 47, 48, 50, 51};
    /** The inner area, row by row. */
    private static final int[] PLACES = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    static final String[] SORTS = {"new", "old", "rare"};

    private final SystematicPlugin plugin;
    private final TitleMechanic titles;
    private final Map<UUID, Integer> sort = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> page = new ConcurrentHashMap<>();

    public TitleMenu(SystematicPlugin plugin, TitleMechanic titles) {
        this.plugin = plugin;
        this.titles = titles;
    }

    private Icons icons() {
        return plugin.icons();
    }

    /** His copies of titles that are in the file, in the order he has chosen. */
    List<TitleBook.Copy> shown(UUID who, int how) {
        List<TitleBook.Copy> all = new ArrayList<>(titles.book().collection(who));
        all.removeIf(c -> titles.rules().get(c.title()) == null);
        Comparator<TitleBook.Copy> newest = Comparator.comparingLong(TitleBook.Copy::time).thenComparingLong(TitleBook.Copy::id).reversed();
        all.sort(switch (how) {
            case 1 -> newest.reversed();
            case 2 -> Comparator.<TitleBook.Copy>comparingInt(c -> -titles.rules().get(c.title()).rarity().order()).thenComparing(newest);
            default -> newest;
        });
        return all;
    }

    public void open(Player viewer) {
        page.put(viewer.getUniqueId(), 0);
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "titles", "player", viewer.getName()), 6, false, m -> draw(m, viewer)));
    }

    private void draw(Menu m, Player viewer) {
        UUID id = viewer.getUniqueId();
        icons().fill(m, viewer, "filler", FRAME);
        icons().fill(m, viewer, "corner", CORNERS);
        int how = sort.getOrDefault(id, 0);
        List<TitleBook.Copy> all = shown(id, how);
        int pages = Math.max(1, (all.size() + PLACES.length - 1) / PLACES.length);
        int at = Math.min(page.getOrDefault(id, 0), pages - 1);
        long active = titles.book().active(id);
        for (int i = 0; i < PLACES.length && at * PLACES.length + i < all.size(); i++) {
            TitleBook.Copy c = all.get(at * PLACES.length + i);
            TitleRules.Title t = titles.rules().get(c.title());
            String[] words = titles.values(t, c.title());
            String[] values = new String[words.length + 2];
            System.arraycopy(words, 0, values, 0, words.length);
            values[words.length] = "active";
            values[words.length + 1] = c.id() == active ? icons().line("gui.titles.copy.is-active") : "";
            ItemStack item = icons().item(new ItemStack(Material.NAME_TAG), viewer, "titles", "copy", values);
            if (c.id() == active) {
                item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
            }
            long copy = c.id();
            m.put(PLACES[i], item, (p, type) -> click(p, copy, type));
        }
        m.put(icons().slot("titles", "unset", 46), icons().button(viewer, "titles", "unset", Material.RED_DYE), (p, t) -> {
            if (titles.book().active(p.getUniqueId()) == 0) {
                plugin.messages().send(p, "titles.none-active");
            } else if (titles.activate(p, 0)) {
                plugin.messages().send(p, "titles.unset");
                plugin.sound(p, "done");
            }
        });
        StringBuilder sorts = new StringBuilder();
        for (int i = 0; i < SORTS.length; i++) {
            sorts.append(sorts.length() == 0 ? "" : "\n").append(icons().line(i == how ? "gui.titles.sort.current" : "gui.titles.sort.other", "name", icons().line("gui.titles.sort." + SORTS[i])));
        }
        m.put(icons().slot("titles", "sort", 49), icons().button(viewer, "titles", "sort", Material.HOPPER, "sorts", sorts.toString(), "count", String.valueOf(all.size())),
                (p, t) -> sort.put(p.getUniqueId(), (how + (t.isRightClick() ? SORTS.length - 1 : 1)) % SORTS.length));
        if (at > 0) {
            m.put(48, icons().button(viewer, "titles", "previous", Material.ARROW, "page", String.valueOf(at), "pages", String.valueOf(pages)), (p, t) -> page.put(p.getUniqueId(), at - 1));
        }
        if (at < pages - 1) {
            m.put(50, icons().button(viewer, "titles", "next", Material.ARROW, "page", String.valueOf(at + 2), "pages", String.valueOf(pages)), (p, t) -> page.put(p.getUniqueId(), at + 1));
        }
        m.put(icons().slot("titles", "close", 52), icons().button(viewer, "titles", "close", Material.ARROW), (p, t) -> p.closeInventory());
    }

    private void click(Player p, long copy, ClickType type) {
        if (type.isRightClick()) {
            String said = titles.tag(p, copy);
            plugin.messages().send(p, said);
            plugin.sound(p, said.equals("titles.tagged") ? "done" : "refused");
        } else if (type.isLeftClick()) {
            if (titles.book().active(p.getUniqueId()) == copy) {
                return;
            }
            if (titles.activate(p, copy)) {
                TitleBook.Copy c = titles.book().get(copy);
                plugin.messages().send(p, "titles.set", titles.values(titles.rules().get(c.title()), c.title()));
                plugin.sound(p, "done");
            }
        }
    }
}
