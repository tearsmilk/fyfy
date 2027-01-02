package me.tearsmilk.buyerfy.gui;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.sell.Catalog;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Everything of the config that is changed often. What is set here is one line in a file, see {@link me.tearsmilk.buyerfy.util.Edits}. */
public final class AdminMenu {

    private final BuyerFyPlugin plugin;

    public AdminMenu(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void show(Player p, String key, int rows, java.util.function.Consumer<Menu> draw, String... values) {
        if (p.hasPermission("buyerfy.admin")) {
            plugin.menuListener().open(p, new Menu(plugin.icons().title(p, key, values), rows, false, draw));
        }
    }

    private void set(Player p, String path, Object value) {
        done(p, plugin.edits().set("config.yml", value, path.split("\\.")));
    }

    private void done(Player p, boolean ok) {
        if (!ok) {
            plugin.messages().send(p, "admin.not-saved");
        }
    }

    private String yes(boolean on) {
        return plugin.messages().raw(on ? "gui.admin.state-on" : "gui.admin.state-off", String.valueOf(on));
    }

    public void open(Player p) {
        show(p, "admin", 4, m -> {
            Icons icons = plugin.icons();
            icons.fill(m, p, "filler", 0, 1, 2, 3, 4, 5, 6, 7, 8, 27, 28, 29, 30, 31, 32, 33, 34, 35);
            m.put(10, icons.button(p, "admin", "goods", Material.CHEST, "count", String.valueOf(plugin.catalog().goods.size())), (pl, t) -> list(pl, false, 0));
            m.put(11, icons.button(p, "admin", "season", Material.SUNFLOWER, "count", String.valueOf(plugin.catalog().season == null ? 0 : plugin.catalog().season.size())),
                    (pl, t) -> list(pl, true, 0));
            int minutes = plugin.catalog().rules.rotationMinutes;
            m.put(12, icons.button(p, "admin", "rotation", Material.CLOCK, "minutes", String.valueOf(minutes)), (pl, t) -> {
                if (t.isShiftClick()) {
                    plugin.market().rotate(Clock.now());
                } else {
                    set(pl, "rotation.minutes", Math.max(5, minutes + (t.isLeftClick() ? 5 : -5)));
                }
            });
            int items = plugin.catalog().rules.rotationItems;
            m.put(13, icons.button(p, "admin", "amount", Material.BOOK, "items", String.valueOf(items)), (pl, t) -> set(pl, "rotation.items", Math.max(0, items + (t.isLeftClick() ? 5 : -5))));
            flag(m, p, 14, "hot", Material.BLAZE_POWDER, "hot.enabled", plugin.catalog().rules.hot);
            flag(m, p, 15, "demand", Material.REPEATER, "demand.enabled", plugin.catalog().rules.demand);
            boolean loud = !plugin.getConfig().getString("announce.rotation", "all").equalsIgnoreCase("none");
            m.put(16, icons.button(p, "admin", "announce", Material.BELL, "state", yes(loud)), (pl, t) -> set(pl, "announce.rotation", loud ? "none" : "all"));
            String language = plugin.getConfig().getString("language", "ru_ru");
            m.put(19, icons.button(p, "admin", "language", Material.OAK_SIGN, "language", language), (pl, t) -> set(pl, "language", language.equals("ru_ru") ? "en_en" : "ru_ru"));
            m.put(20, icons.button(p, "admin", "npc", Material.VILLAGER_SPAWN_EGG), (pl, t) -> {
                if (t.isLeftClick()) {
                    plugin.spots().create(pl.getLocation());
                    plugin.messages().send(pl, "npc.created");
                } else {
                    plugin.messages().send(pl, plugin.spots().removeNear(pl.getLocation()) == null ? "npc.none" : "npc.removed");
                }
            });
            m.put(21, icons.button(p, "admin", "season-rotate", Material.FIREWORK_ROCKET), (pl, t) -> {
                if (t.isShiftClick() && !plugin.market().rotateSeason(Clock.now())) {
                    plugin.messages().send(pl, "season.off");
                }
            });
            m.put(25, icons.button(p, "admin", "reload", Material.COMMAND_BLOCK), (pl, t) -> {
                plugin.apply();
                plugin.messages().send(pl, "admin.reloaded");
            });
            m.put(31, icons.button(p, "common", "back", Material.ARROW), (pl, t) -> plugin.menus().trade(pl));
        });
    }

    private void flag(Menu m, Player p, int slot, String button, Material icon, String path, boolean on) {
        m.put(slot, plugin.icons().button(p, "admin", button, icon, "state", yes(on)), (pl, t) -> set(pl, path, !on));
    }

    private List<Goods> all(boolean season) {
        return season ? plugin.catalog().season == null ? new ArrayList<>() : plugin.catalog().season : plugin.catalog().goods;
    }

    private void list(Player p, boolean season, int start) {
        int[] page = {start};
        show(p, season ? "admin-season" : "admin-goods", 6, m -> {
            List<Goods> all = all(season);
            int pages = Math.max(1, (all.size() + 44) / 45);
            page[0] = Math.max(0, Math.min(page[0], pages - 1));
            Icons icons = plugin.icons();
            for (int i = 0; i < 45 && page[0] * 45 + i < all.size(); i++) {
                Goods g = all.get(page[0] * 45 + i);
                m.put(i, icons.item(icons.goods(g), p, "admin", "one", values(g, season)), (pl, t) -> edit(pl, season, g.key, page[0]));
            }
            icons.fill(m, p, "filler", 45, 46, 47, 48, 49, 50, 51, 52, 53);
            String[] values = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
            if (page[0] > 0) {
                m.put(45, icons.button(p, "common", "previous", Material.ARROW, values), (pl, t) -> page[0]--);
            }
            if (page[0] < pages - 1) {
                m.put(53, icons.button(p, "common", "next", Material.ARROW, values), (pl, t) -> page[0]++);
            }
            m.put(48, icons.button(p, "common", "back", Material.ARROW), (pl, t) -> open(pl));
            m.put(50, icons.button(p, "admin", "add", Material.LIME_DYE), null);
            m.onOffer((pl, item) -> add(pl, item, season));
        });
    }

    private String[] values(Goods g, boolean season) {
        return new String[] {"name", plugin.name(g, season), "key", g.key, "min", BuyerFyPlugin.number(g.min), "max", BuyerFyPlugin.number(g.max),
                "limit", g.limit < 0 ? plugin.messages().raw("gui.admin.usual", "-") : String.valueOf(g.limit),
                "day", g.dayLimit < 0 ? plugin.messages().raw("gui.admin.usual", "-") : String.valueOf(g.dayLimit),
                "category", category(g.category), "always", yes(g.always), "match", g.match.name().toLowerCase(Locale.ROOT)};
    }

    private String category(String id) {
        Catalog.Category c = plugin.catalog().categories.get(id);
        return c == null ? id : plugin.menus().category(c);
    }

    private void edit(Player p, boolean season, String key, int page) {
        show(p, "admin-edit", 3, m -> {
            Goods g = all(season).stream().filter(x -> x.key.equals(key)).findFirst().orElse(null);
            Icons icons = plugin.icons();
            icons.fill(m, p, "filler", 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26);
            m.put(18, icons.button(p, "common", "back", Material.ARROW), (pl, t) -> list(pl, season, page));
            if (g == null) {
                return;
            }
            String[] v = values(g, season);
            m.put(4, icons.item(icons.goods(g), p, "admin", "one-look", v), null);
            m.put(10, icons.button(p, "admin", "price", Material.GOLD_INGOT, v), (pl, t) -> plugin.menuListener().ask(pl, "ask.price", text -> {
                if (Catalog.price(text) == null) {
                    plugin.messages().send(pl, "admin.bad-price");
                } else {
                    done(pl, plugin.edits().goods(season, key, "price", text.replace(',', '.').replace(" ", "")));
                }
                edit(pl, season, key, page);
            }));
            number(m, p, season, g, page, 11, "limit", "limit", v);
            if (!season) {
                number(m, p, false, g, page, 12, "day-limit", "day", v);
                List<String> categories = new ArrayList<>(plugin.catalog().categories.keySet());
                String next = categories.get((categories.indexOf(g.category) + 1) % categories.size());
                m.put(13, icons.button(p, "admin", "category", Material.PAPER, v), (pl, t) -> done(pl, plugin.edits().goods(false, key, "category", next)));
            }
            m.put(14, icons.button(p, "admin", "always", Material.LEVER, v), (pl, t) -> done(pl, plugin.edits().goods(season, key, season ? "must" : "always", !g.always)));
            m.put(16, icons.button(p, "admin", "remove", Material.BARRIER, v), (pl, t) -> {
                if (t.isShiftClick()) {
                    done(pl, plugin.edits().set(season ? "season.yml" : "items.yml", null, "items", key));
                    list(pl, season, page);
                }
            });
        }, "key", key);
    }

    private void number(Menu m, Player p, boolean season, Goods g, int page, int slot, String setting, String button, String[] v) {
        m.put(slot, plugin.icons().button(p, "admin", button, Material.COMPARATOR, v), (pl, t) -> plugin.menuListener().ask(pl, "ask.limit", text -> {
            if (text.equals("-")) {
                done(pl, plugin.edits().goods(season, g.key, setting, null));
            } else if (text.matches("\\d{1,9}")) {
                done(pl, plugin.edits().goods(season, g.key, setting, Integer.parseInt(text)));
            } else {
                plugin.messages().send(pl, "admin.bad-number");
            }
            edit(pl, season, g.key, page);
        }));
    }

    /** An item of the own inventory: a plain resource by its material, anything else with everything on it. */
    private void add(Player p, ItemStack item, boolean season) {
        plugin.menuListener().ask(p, "ask.price", text -> {
            if (Catalog.price(text) == null) {
                plugin.messages().send(p, "admin.bad-price");
                return;
            }
            String key = item.hasItemMeta() ? free(item.getType().name().toLowerCase(Locale.ROOT), season) : item.getType().name();
            if (add(p, key, text.replace(',', '.').replace(" ", ""), item, item.hasItemMeta() ? "exact" : null, season)) {
                edit(p, season, key, 0);
            }
        });
    }

    private String free(String word, boolean season) {
        List<String> used = new ArrayList<>();
        all(season).forEach(g -> used.add(g.key));
        for (int i = 1; ; i++) {
            if (!used.contains(word + "_" + i) && plugin.saved().get(word + "_" + i) == null) {
                return word + "_" + i;
            }
        }
    }

    /** @param match exact, name or material; null = the plain material */
    public boolean add(Player p, String key, String price, ItemStack item, String match, boolean season) {
        java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
        if (match != null) {
            plugin.saved().put(key, item);
            entry.put("item", "saved:" + key);
            entry.put("match", match);
        } else if (!key.equalsIgnoreCase(item.getType().name())) {
            entry.put("item", item.getType().name());
        }
        entry.put("price", price);
        entry.put(season ? "group" : "category", "other");
        boolean ok = plugin.edits().set(season ? "season.yml" : "items.yml", entry, "items", key);
        plugin.messages().send(p, ok ? "admin.added" : "admin.not-saved", "key", key, "price", price);
        return ok;
    }

}
