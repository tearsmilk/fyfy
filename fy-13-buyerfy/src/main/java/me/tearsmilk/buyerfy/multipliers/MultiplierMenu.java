package me.tearsmilk.buyerfy.multipliers;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.gui.Menu;
import me.tearsmilk.buyerfy.multipliers.MultiplierRules.Category;
import me.tearsmilk.buyerfy.multipliers.MultiplierRules.Lot;
import me.tearsmilk.buyerfy.stages.StageBook;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.till.Page;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The page of the multipliers with its shop, and the page with the goods of one category. */
final class MultiplierMenu {

    private static final int ROWS = 6;
    /** Goods on one page: all rows but the last. */
    private static final int PAGE = 45;
    private final BuyerFyPlugin plugin;
    private final Multipliers multipliers;

    MultiplierMenu(BuyerFyPlugin plugin, Multipliers multipliers) {
        this.plugin = plugin;
        this.multipliers = multipliers;
    }

    private String text(String path) {
        return multipliers.files().texts().raw(path, "");
    }

    private Menu menu(Player p, String title, Consumer<Menu> draw) {
        return new Menu(Messages.format(p, text(title)), ROWS, true, draw);
    }

    void open(Player p) {
        plugin.menuListener().open(p, menu(p, "menu.title", m -> {
            Page page = new Page(multipliers.files(), m, p);
            page.panes("frame", Material.WHITE_STAINED_GLASS_PANE);
            page.panes("side", Material.RED_STAINED_GLASS_PANE);
            UUID id = p.getUniqueId();
            MultiplierRules rules = multipliers.rules();
            for (Category c : rules.categories.values()) {
                if (c.slot >= 0) {
                    page.put(c.slot, "category", Page.icon(c.icon, Material.PAPER), (x, t) -> goods(x, c.id, 0), "category", multipliers.name(c.id), "mine", mine(multipliers.mine(id, c.id)));
                }
            }
            page.button("info", 8, Material.WRITABLE_BOOK, null, "one", percent(1), "two", percent(2), "three", percent(3), "mine", all(id));
            shop(page, id, "random", 40, Material.CHEST);
            shop(page, id, "day", 48, Material.BREWING_STAND);
            shop(page, id, "week", 49, Material.NETHER_WART);
            shop(page, id, "mega", 50, Material.CHEST);
            page.button("back", 53, Material.ARROW, (x, t) -> plugin.menus().trade(x));
        }));
    }

    private String percent(int level) {
        return BuyerFyPlugin.number(plugin.stages().percent(level));
    }

    private String line(StageBook.Buff b, String path) {
        return text(path).replace("{category}", multipliers.name(b.scope.isEmpty() ? MultiplierRules.ALL : b.scope)).replace("{level}", Multipliers.roman(b.level))
                .replace("{percent}", percent(b.level)).replace("{stacks}", multipliers.stacks(b.items));
    }

    /** One line for each level he has of a category; the same level from two sources is one. */
    private String mine(List<StageBook.Buff> all) {
        if (all.isEmpty()) {
            return text("menu.none").replace("{stacks}", multipliers.stacks(0));
        }
        List<String> out = new ArrayList<>();
        for (int level = 3; level > 0; level--) {
            int l = level;
            long items = all.stream().filter(b -> b.level == l).mapToLong(b -> b.items).sum();
            if (items > 0) {
                out.add(text("menu.level").replace("{level}", Multipliers.roman(l)).replace("{percent}", percent(l)).replace("{stacks}", multipliers.stacks(items)));
            }
        }
        return String.join("\n", out);
    }

    private String all(UUID id) {
        List<String> out = new ArrayList<>();
        for (StageBook.Buff b : plugin.stages().buffs(id)) {
            if (b.items > 0) {
                out.add(line(b, "menu.line"));
            }
        }
        return out.isEmpty() ? text("menu.nothing") : String.join("\n", out);
    }

    private void shop(Page page, UUID id, String kind, int slot, Material usual) {
        int price = multipliers.rules().price(kind);
        if (price == 0) {
            return;
        }
        long period = multipliers.period(kind);
        String cost = multipliers.pebbles(price);
        String buy = text("menu.buy").replace("{price}", cost);
        if (kind.equals("random") || kind.equals("mega")) {
            boolean busy = kind.equals("random") && multipliers.busy(id);
            page.button(kind, slot, usual, (x, t) -> multipliers.buy(x, kind, period), "buy", busy ? text("menu.busy") : buy,
                    "stacks", multipliers.stacks(plugin.stages().left(id, kind)));
            return;
        }
        Lot lot = multipliers.rules().offer(kind, id, period);
        boolean bought = multipliers.bought(id, kind);
        Menu.Click click = (x, t) -> {
            if (t.isRightClick()) {
                goods(x, lot.category, 0);
            } else {
                multipliers.buy(x, kind, period);
            }
        };
        String[] values = {"category", multipliers.name(lot.category), "level", Multipliers.roman(lot.level), "stacks", multipliers.stacks((long) lot.stacks * Multipliers.STACK),
                "buy", bought ? text("menu.bought") : buy, "time", multipliers.time(multipliers.rest(kind))};
        if (kind.equals("week") && multipliers.files().settings().getString("menu.week.item", "").isEmpty()) { // the week looks like its category
            page.button(kind, slot, Page.icon(multipliers.rules().categories.get(lot.category).icon, usual), click, values);
        } else {
            page.button(kind, slot, usual, click, values);
        }
    }

    /** What the multiplier of a category is for. */
    private void goods(Player viewer, String category, int first) {
        int[] page = {first};
        plugin.menuListener().open(viewer, menu(viewer, "menu.goods.title", m -> {
            Page p = new Page(multipliers.files(), m, viewer);
            Category c = multipliers.rules().categories.get(category);
            List<ItemStack> all = c == null ? new ArrayList<>() : multipliers.goods(c).stream().map(Goods::item).filter(i -> i != null).collect(Collectors.toList());
            int pages = Math.max(1, (all.size() + PAGE - 1) / PAGE);
            page[0] = Math.floorMod(page[0], pages);
            for (int i = 0; i < PAGE && page[0] * PAGE + i < all.size(); i++) {
                m.put(i, all.get(page[0] * PAGE + i), null); // the game shows its own name in the language of the player
            }
            p.panes("goods-frame", Material.WHITE_STAINED_GLASS_PANE);
            p.panes("goods-side", Material.RED_STAINED_GLASS_PANE);
            String[] values = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages), "count", String.valueOf(all.size()), "category", multipliers.name(category)};
            p.button("previous", 48, Material.SPECTRAL_ARROW, pages == 1 ? null : (x, t) -> page[0]--, values);
            p.button("next", 50, Material.SPECTRAL_ARROW, pages == 1 ? null : (x, t) -> page[0]++, values);
            p.button("goods-back", 53, Material.ARROW, (x, t) -> open(x), values);
        }));
    }
}
