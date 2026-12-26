package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.loot.LootTable;
import me.tearsmilk.eventyfy.loot.LootTables;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Screens in which an admin changes the lists of loot.yml. Every change is written at once. */
public final class LootEditor {

    private static final int PAGE = Menus.PAGE;

    private final EventyFyPlugin plugin;
    private final Menus menus;
    private final Icons icons;

    LootEditor(Menus menus) {
        this.menus = menus;
        this.plugin = menus.plugin;
        this.icons = menus.icons;
    }

    private LootTables tables() {
        return plugin.loot().tables();
    }

    private static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100D);
    }

    private static String range(double min, double max) {
        return min == max ? number(min) : number(min) + "-" + number(max);
    }

    // ---------------------------------------------------------------- all lists

    /** Names of the volcanoes that use the list, one a line. */
    private String users(String table) {
        StringBuilder out = new StringBuilder();
        for (VolcanoKind k : plugin.kinds().all()) {
            for (Source s : Source.of(plugin, k)) {
                if (s.table.equals(table)) {
                    out.append(out.length() == 0 ? "" : "\n").append(k.name).append(s.mark.isEmpty() ? "" : " " + s.mark);
                    break;
                }
            }
        }
        for (String id : tables().ids()) {
            if (tables().get(id).entries.stream().anyMatch(e -> table.equals(e.table))) {
                out.append(out.length() == 0 ? "" : "\n").append(tables().get(id).title);
            }
        }
        ConfigurationSection best = plugin.getConfig().getConfigurationSection("best.places");
        if (best != null && plugin.getConfig().getBoolean("best.enabled")
                && best.getKeys(false).stream().anyMatch(place -> table.equals(best.getString(place + ".loot")))) {
            out.append(out.length() == 0 ? "" : "\n").append(plugin.messages().plain("gui.tables.best"));
        }
        return out.length() == 0 ? plugin.messages().plain("gui.tables.nobody") : out.toString();
    }

    public void tables(Player player, int page) {
        Menu menu = icons.menu(player, "tables", 6);
        List<String> ids = new ArrayList<>(tables().ids());
        for (int i = 0; i < Math.min(PAGE, ids.size() - page * PAGE); i++) {
            LootTable t = tables().get(ids.get(page * PAGE + i));
            menu.put(10 + i / 7 * 9 + i % 7, icons.button(player, "tables", "table", Material.CHEST, "name", t.title, "id", t.id,
                    "count", String.valueOf(t.entries.size()), "users", users(t.id)), (p, c) -> table(p, t.id, 0));
        }
        menu.put(menu.size() - 5, icons.button(player, "tables", "help", Material.BOOK), null);
        menus.pages(player, menu, page, ids.size(), n -> tables(player, n));
        menus.back(player, menu, () -> menus.main(player));
        menus.listener.open(player, menu);
    }

    // ---------------------------------------------------------------- one list

    public void table(Player player, String id, int page) {
        LootTable t = tables().get(id);
        if (t == null) {
            tables(player, 0);
            return;
        }
        if (page > 0 && page * PAGE >= t.entries.size()) {
            table(player, id, page - 1);
            return;
        }
        Menu menu = icons.menu(player, "table", 6, "name", t.title, "id", t.id);
        menu.put(4, icons.button(player, "table", "help", Material.BOOK, "name", t.title, "id", t.id, "count", String.valueOf(t.entries.size())), null);
        for (int i = 0; i < Math.min(PAGE, t.entries.size() - page * PAGE); i++) {
            LootTable.Entry e = t.entries.get(page * PAGE + i);
            ItemStack icon = icon(player, e);
            List<String> lore = new ArrayList<>();
            for (String line : plugin.messages().rawList("gui.table.entry.lore")) {
                lore.add(me.tearsmilk.eventyfy.util.Messages.format(null, line, "percent", Menus.percent(t.share(e)),
                        "weight", number(e.weight), "chance", number(e.chance)));
            }
            menu.put(10 + i / 7 * 9 + i % 7, Icons.more(icon, lore), (p, c) -> entry(p, id, e, page));
        }
        menu.put(menu.size() - 5, icons.button(player, "table", "money", Material.GOLD_INGOT), (p, c) -> {
            if (!tables().addMoney(id, 100, 300)) {
                plugin.messages().send(p, "editor.failed");
            }
            table(p, id, last(id));
        });
        menu.pick((p, item) -> {
            plugin.messages().send(p, tables().add(id, item) ? "editor.added" : "editor.failed", "name", t.title);
            table(p, id, last(id));
        });
        menus.pages(player, menu, page, t.entries.size(), n -> table(player, id, n));
        menus.back(player, menu, () -> tables(player, 0));
        menus.listener.open(player, menu);
    }

    private int last(String id) {
        LootTable t = tables().get(id);
        return t == null ? 0 : Math.max(0, t.entries.size() - 1) / PAGE;
    }

    /** As players see it; a list inside a list and an unknown item get a text. */
    private ItemStack icon(Player player, LootTable.Entry e) {
        if (e.table != null) {
            LootTable inner = tables().get(e.table);
            return icons.button(player, "table", "inner", Material.CHEST, "name", inner == null ? e.table : inner.title, "id", e.table);
        }
        if (e.item != null && tables().icon(e).getType() == Material.BARRIER) {
            return icons.button(player, "table", "unknown", Material.BARRIER, "item", e.item.length() > 40 ? e.item.substring(0, 40) + "..." : e.item);
        }
        return menus.entry(player, e);
    }

    // ---------------------------------------------------------------- one line of a list

    /** The line may have been changed by somebody else meanwhile: then the list is shown again. */
    private void entry(Player player, String id, LootTable.Entry e, int page) {
        LootTable t = tables().get(id);
        int index = t == null ? -1 : t.entries.indexOf(e);
        if (index < 0) {
            plugin.messages().send(player, "editor.changed");
            table(player, id, page);
            return;
        }
        Menu menu = icons.menu(player, "entry", 6, "name", t.title, "id", t.id);
        menu.put(4, icon(player, e), null);
        row(player, menu, 1, "weight", Material.ANVIL, number(e.weight), 1, 10, (p, d) -> set(p, id, index, e, page, "weight", clamp(e.weight + d, 0, 1e6)));
        row(player, menu, 2, "chance", Material.COMPARATOR, number(e.chance), 1, 10, (p, d) -> set(p, id, index, e, page, "chance", clamp(e.chance + d, 0, 100)));
        boolean money = e.money != null;
        if (money || e.item != null) {
            double min = money ? e.money[0] : e.min;
            double max = money ? e.money[1] : e.max;
            String key = money ? "money" : "amount";
            double low = money ? 0 : 1;
            double high = money ? 1e9 : 6400;
            int step = money ? 10 : 1;
            int big = money ? 100 : 10;
            row(player, menu, 3, money ? "money-min" : "min", money ? Material.GOLD_NUGGET : Material.STONE_BUTTON, number(min), step, big, (p, d) -> {
                double v = clamp(min + d, low, high);
                set(p, id, index, e, page, key, text(v, Math.max(v, max)));
            });
            row(player, menu, 4, money ? "money-max" : "max", money ? Material.GOLD_INGOT : Material.STONE, number(max), step, big, (p, d) -> {
                double v = clamp(max + d, low, high);
                set(p, id, index, e, page, key, text(Math.min(v, min), v));
            });
        }
        ItemStack star = icons.button(player, "entry", "rare", Material.NETHER_STAR, "state", plugin.messages().plain(e.rare ? "gui.entry.is" : "gui.entry.is-not"));
        menu.put(49, e.rare ? Icons.glow(star) : star, (p, c) -> set(p, id, index, e, page, "rare", !e.rare));
        menu.put(51, icons.button(player, "entry", "remove", Material.LAVA_BUCKET), (p, c) -> {
            if (!c.isShiftClick()) {
                entry(p, id, e, page); // the hint says how
                return;
            }
            plugin.messages().send(p, tables().remove(id, e) ? "editor.removed" : "editor.changed");
            table(p, id, page);
        });
        menus.back(player, menu, () -> table(player, id, page));
        menus.listener.open(player, menu);
    }

    private static Object text(double min, double max) {
        return min == max ? (Object) (min == Math.rint(min) ? (Object) (long) min : min) : range(min, max);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, Math.round(v * 100) / 100D));
    }

    private void set(Player p, String id, int index, LootTable.Entry e, int page, String key, Object value) {
        Object v = value instanceof Double && (Double) value == Math.rint((Double) value) ? (Object) ((Double) value).longValue() : value;
        if (!tables().set(id, e, key, v)) {
            plugin.messages().send(p, "editor.changed");
            table(p, id, page);
            return;
        }
        LootTable now = tables().get(id);
        if (now == null || index >= now.entries.size()) { // the file was edited by hand at the same moment
            table(p, id, page);
            return;
        }
        entry(p, id, now.entries.get(index), page);
    }

    private interface Step {
        void by(Player p, double amount);
    }

    /** -10 -1 [value] +1 +10 */
    private void row(Player player, Menu menu, int line, String name, Material look, String value, int step, int big, Step to) {
        int at = line * 9 + 2;
        for (int d : Arrays.asList(-big, -step, step, big)) {
            ItemStack b = icons.button(player, "entry", d < 0 ? "less" : "more", d < 0 ? Material.RED_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE, "step", String.valueOf(Math.abs(d)));
            menu.put(at + (d == -big ? 0 : d == -step ? 1 : d == step ? 3 : 4), b, (p, c) -> to.by(p, d));
        }
        menu.put(at + 2, icons.button(player, "entry", name, look, "value", value), null);
    }

    /** The word of a command names a list, any case. */
    boolean has(String id) {
        return tables().get(id.toLowerCase(Locale.ROOT)) != null;
    }
}
