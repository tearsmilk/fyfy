package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Kind;
import me.tearsmilk.enchantfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import net.kyori.adventure.text.Component;
import me.tearsmilk.enchantfy.util.Texts;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** /enchant admin: every book of every enchantment and level, to take. What is shown never leaves the menu: a click gives new books. */
public final class AdminMenu {

    public enum Category {
        ALL, VANILLA, CUSTOM, MENDING;

        boolean has(EnchantType t) {
            return this == ALL || t.kind().name().equals(name());
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    record Entry(EnchantType type, int level) {}

    static final String PERMISSION = "enchantfy.admin";
    static final int ROWS = 6;
    /** The inside of the frame: rows 1 to 4, columns 1 to 7. */
    static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    static final int PREVIOUS = 46;
    static final int[] CATEGORY_SLOTS = {47, 48, 49, 50};
    static final int INFO = 51;
    static final int NEXT = 52;
    /** Books do not stack, so a shift click gives this many single books (as many as there are free places). */
    static final int STACK = 16;

    private final EnchantFyPlugin plugin;
    private final Menus menus;

    AdminMenu(EnchantFyPlugin plugin, Menus menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    /** Every book of the category, in the order of config.yml, the levels from low to high. */
    static List<Entry> entries(Collection<EnchantType> all, Category category) {
        List<Entry> out = new ArrayList<>();
        for (EnchantType t : all) {
            if (category.has(t)) {
                for (int l : t.steps()) {
                    out.add(new Entry(t, l));
                }
            }
        }
        return out;
    }

    static int pages(int count) {
        return Math.max(1, (count + SLOTS.length - 1) / SLOTS.length);
    }

    static int clampPage(int page, int count) {
        return Math.max(0, Math.min(page, pages(count) - 1));
    }

    public void open(Player player, Category category, int page) {
        if (!player.hasPermission(PERMISSION)) {
            plugin.messages().send(player, "command.no-permission");
            return;
        }
        State s = new State(category, clampPage(page, entries(plugin.registry().all(), category).size()));
        int pages = pages(entries(plugin.registry().all(), category).size());
        String title = Messages.format(player, plugin.messages().raw("gui.admin.title", "{page}/{pages}"), "page", String.valueOf(s.page + 1), "pages", String.valueOf(pages));
        plugin.menuListener().open(player, new Menu(title, ROWS, false, menu -> draw(menu, player, s)));
    }

    private static final class State {
        Category category;
        int page;

        State(Category category, int page) {
            this.category = category;
            this.page = page;
        }
    }

    private void draw(Menu menu, Player p, State s) {
        Messages m = plugin.messages();
        Look.frame(menu);
        List<Entry> list = entries(plugin.registry().all(), s.category);
        int pages = pages(list.size());
        s.page = clampPage(s.page, list.size());
        int from = s.page * SLOTS.length;
        for (int i = 0; i < SLOTS.length && from + i < list.size(); i++) {
            Entry e = list.get(from + i);
            menu.put(SLOTS[i], shown(m, p, e), (pl, type) -> take(pl, e, type));
        }
        if (s.page > 0) {
            menu.put(PREVIOUS, Look.button(m, p, Material.ARROW, "admin.previous", false, "page", String.valueOf(s.page), "pages", String.valueOf(pages)),
                    (pl, t) -> open(pl, s.category, s.page - 1));
        }
        if (s.page + 1 < pages) {
            menu.put(NEXT, Look.button(m, p, Material.ARROW, "admin.next", false, "page", String.valueOf(s.page + 2), "pages", String.valueOf(pages)),
                    (pl, t) -> open(pl, s.category, s.page + 1));
        }
        Category[] all = Category.values();
        Material[] looks = {Material.BOOKSHELF, Material.ENCHANTING_TABLE, Material.NETHER_STAR, Material.EXPERIENCE_BOTTLE};
        for (int i = 0; i < all.length; i++) {
            Category c = all[i];
            boolean chosen = c == s.category;
            String name = m.raw("gui.admin.categories." + c.key(), c.key());
            String line = Look.fill(m.raw(chosen ? "gui.admin.chosen" : "gui.admin.other", "{name}"), "name", name);
            menu.put(CATEGORY_SLOTS[i], Look.button(m, p, looks[i], "admin.category", chosen, "name", line,
                    "count", String.valueOf(entries(plugin.registry().all(), c).size())), chosen ? null : (pl, t) -> open(pl, c, 0));
        }
        menu.put(INFO, Look.button(m, p, Material.KNOWLEDGE_BOOK, "admin.info", false), (pl, t) -> menus.info().open(pl));
    }

    /** The real book with the lines of how to take it below. */
    private ItemStack shown(Messages m, Player p, Entry e) {
        ItemStack book = plugin.books().create(e.type(), e.level());
        List<Component> lore = new ArrayList<>(book.lore() == null ? List.of() : book.lore());
        for (String line : Look.lines(p, m.rawList("gui.admin.take"), "stack", String.valueOf(STACK), "id", e.type().id(), "level", String.valueOf(e.level()))) {
            lore.add(Texts.line(line));
        }
        book.lore(lore);
        return book;
    }

    private void take(Player p, Entry e, ClickType type) {
        if (!p.hasPermission(PERMISSION)) {
            p.closeInventory();
            plugin.messages().send(p, "command.no-permission");
            return;
        }
        EnchantType now = plugin.registry().get(e.type().id());
        if (now == null || !now.valid(e.level())) {
            return; // switched off by a reload meanwhile
        }
        int want = type.isShiftClick() ? STACK : 1;
        int given = give(p.getInventory(), () -> plugin.books().create(now, e.level()), want);
        String level = menus.level(now, e.level());
        if (given == 0) {
            plugin.messages().send(p, "gui.admin.full");
        } else {
            plugin.messages().send(p, "gui.admin.took", "enchant", plugin.names().name(now), "level", level, "amount", String.valueOf(given));
        }
    }

    /** Puts up to this many new books into free places; none is dropped. @return how many went in */
    static int give(PlayerInventory inv, java.util.function.Supplier<ItemStack> book, int want) {
        int given = 0;
        while (given < want) {
            ItemStack one = book.get();
            if (!inv.addItem(one).isEmpty()) {
                break; // it did not fit, nothing was added
            }
            given++;
        }
        return given;
    }
}
