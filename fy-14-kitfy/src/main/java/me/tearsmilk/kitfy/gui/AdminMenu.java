package me.tearsmilk.kitfy.gui;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.kit.Version;
import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/** Kits made and changed in the game. A setting is one line in kits/NAME.yml; the items are copies, nothing of the admin's own is used up. */
public final class AdminMenu {

    /** One item in the editor. */
    private static final class Cell {
        /** For the file: the item, or the raw text of one this server cannot make. */
        final Object item;
        final int amount;
        /** For the eye; null = it cannot be made here. */
        final ItemStack shown;

        Cell(Object item, int amount, ItemStack shown) {
            this.item = item;
            this.amount = amount;
            this.shown = shown;
        }
    }

    private final KitFyPlugin plugin;

    public AdminMenu(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void show(Player p, String key, int rows, Consumer<Menu> draw, String... values) {
        if (p.hasPermission("kitfy.admin")) {
            plugin.menuListener().open(p, new Menu(plugin.icons().title(p, key, values), rows, false, draw));
        }
    }

    private String yes(boolean on) {
        return plugin.messages().raw(on ? "gui.admin.state-on" : "gui.admin.state-off", String.valueOf(on));
    }

    // ---------------------------------------------------------------- all kits

    public void open(Player p) {
        int[] page = {0};
        show(p, "admin", 6, m -> {
            List<Kit> all = new ArrayList<>(plugin.kits().all());
            int pages = Math.max(1, (all.size() + 44) / 45);
            page[0] = Math.max(0, Math.min(page[0], pages - 1));
            Icons icons = plugin.icons();
            for (int i = 0; i < 45 && page[0] * 45 + i < all.size(); i++) {
                Kit k = all.get(page[0] * 45 + i);
                m.put(i, icons.item(plugin.menus().look(k), p, "admin", "one", values(k)), (pl, t) -> {
                    if (t.isRightClick()) {
                        items(pl, k.id);
                    } else {
                        edit(pl, k.id);
                    }
                });
            }
            icons.fill(m, p, "filler", 45, 46, 47, 48, 49, 50, 51, 52, 53);
            String[] numbers = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
            m.put(45, icons.button(p, "common", "back", Material.ARROW), (pl, t) -> plugin.menus().open(pl));
            if (page[0] > 0) {
                m.put(48, icons.button(p, "common", "previous", Material.ARROW, numbers), (pl, t) -> page[0]--);
            }
            m.put(49, icons.button(p, "admin", "create", Material.LIME_DYE), (pl, t) -> plugin.menuListener().ask(pl, "ask.name", text -> create(pl, text.toLowerCase(Locale.ROOT))));
            if (page[0] < pages - 1) {
                m.put(50, icons.button(p, "common", "next", Material.ARROW, numbers), (pl, t) -> page[0]++);
            }
            m.put(53, icons.button(p, "admin", "reload", Material.COMMAND_BLOCK), (pl, t) -> plugin.reloadAll(() -> plugin.messages().send(pl, "admin.reloaded")));
        });
    }

    private String[] values(Kit k) {
        return new String[] {"name", plugin.name(k), "id", k.id, "category", plugin.menus().category(k.category), "cooldown", Span.text(k.rules.cooldown / 1000),
                "price", KitFyPlugin.number(k.price), "once", yes(k.rules.once), "first", yes(k.firstJoin), "enabled", yes(k.enabled), "sell", yes(k.bundle.sell),
                "bundle-price", KitFyPlugin.number(k.bundle.price), "limit", k.rules.limit == 0 ? "-" : k.rules.limit + " / " + Span.text(k.rules.period / 1000),
                "permission", k.permission == null ? yes(false) : k.permission, "count", String.valueOf(k.version == null ? 0 : k.version.entries.size())};
    }

    /** From everything the admin has with him. */
    public void create(Player p, String id) {
        if (!Kit.validId(id)) {
            plugin.messages().send(p, "admin.bad-name");
            return;
        }
        if (plugin.kits().file(id).exists()) {
            plugin.messages().send(p, "admin.exists", "kit", id);
            return;
        }
        List<Kits.Slot> slots = carried(p);
        String text = Kits.text(slots); // on this thread: the items are his
        plugin.read(() -> {
            try {
                SafeFile.write(plugin.kits().itemsFile(id), text);
                SafeFile.write(plugin.kits().file(id), plugin.edits().kit(new LinkedHashMap<>()));
            } catch (IOException e) {
                plugin.getLogger().severe("The kit " + id + " could not be written: " + e.getMessage());
                plugin.messages().send(p, "admin.not-saved");
                return;
            }
            plugin.kits().load();
            plugin.messages().send(p, "admin.created", "kit", id, "count", String.valueOf(slots.size()));
            plugin.sched().entity(p, () -> edit(p, id));
        });
    }

    private static List<Kits.Slot> carried(Player p) {
        List<Kits.Slot> out = new ArrayList<>();
        for (int i = 0; i < 41; i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (item != null && item.getType() != Material.AIR) {
                out.add(new Kits.Slot(i, item.clone(), 1));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- one kit

    /** Change one setting, read the kits again and come back to the menu. */
    private void set(Player p, String id, String setting, Object value) {
        if (!plugin.edits().kit(id, setting, value)) {
            plugin.messages().send(p, "admin.not-saved");
        }
        plugin.reread(p, () -> edit(p, id));
    }

    public void edit(Player p, String id) {
        if (plugin.kits().get(id) == null) {
            plugin.messages().send(p, "kit.unknown");
            return;
        }
        show(p, "admin-edit", 5, m -> {
            Kit k = plugin.kits().get(id);
            Icons icons = plugin.icons();
            icons.fill(m, p, "filler", 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 17, 18, 26, 27, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44);
            m.put(36, icons.button(p, "common", "back", Material.ARROW), (pl, t) -> open(pl));
            if (k == null) {
                return;
            }
            String[] v = values(k);
            m.put(4, icons.item(plugin.menus().look(k), p, "admin", "one-look", v), null);
            m.put(10, icons.button(p, "admin", "items", Material.CHEST, v), (pl, t) -> items(pl, id));
            m.put(11, icons.button(p, "admin", "name", Material.NAME_TAG, v), (pl, t) -> ask(pl, id, "ask.kit-name", "name", text -> text));
            m.put(12, icons.button(p, "admin", "cooldown", Material.CLOCK, v), (pl, t) -> ask(pl, id, "ask.cooldown", "cooldown", text -> Span.seconds(text) < 0 ? null : text));
            m.put(13, icons.button(p, "admin", "price", Material.GOLD_INGOT, v), (pl, t) -> ask(pl, id, "ask.price", "price", AdminMenu::sum));
            m.put(14, icons.button(p, "admin", "limit", Material.COMPARATOR, v), (pl, t) -> plugin.menuListener().ask(pl, "ask.limit", text -> {
                String[] f = text.split("/", 2);
                boolean good = f[0].trim().matches("\\d{1,6}") && (f.length > 1 ? Span.seconds(f[1]) > 0 : f[0].trim().equals("0"));
                if (good && f.length > 1) {
                    plugin.edits().kit(id, "limit.period", f[1].trim());
                }
                if (good) {
                    set(pl, id, "limit.count", Integer.parseInt(f[0].trim()));
                } else {
                    plugin.messages().send(pl, "admin.not-understood");
                    edit(pl, id);
                }
            }));
            m.put(15, icons.button(p, "admin", "category", Material.PAPER, v), (pl, t) -> ask(pl, id, "ask.category", "category",
                    text -> text.toLowerCase(Locale.ROOT).matches("[a-z0-9_-]{1,32}") ? text.toLowerCase(Locale.ROOT) : null));
            m.put(16, icons.button(p, "admin", "icon", Material.ITEM_FRAME, v), (pl, t) -> {
                ItemStack hand = pl.getInventory().getItemInMainHand();
                set(pl, id, "icon", hand.getType() == Material.AIR ? "" : hand.getType().name());
            });
            m.put(19, icons.button(p, "admin", "enabled", Material.LEVER, v), (pl, t) -> set(pl, id, "enabled", !k.enabled));
            m.put(20, icons.button(p, "admin", "once", Material.TOTEM_OF_UNDYING, v), (pl, t) -> set(pl, id, "one-time", !k.rules.once));
            m.put(21, icons.button(p, "admin", "first", Material.OAK_DOOR, v), (pl, t) -> set(pl, id, "first-join", !k.firstJoin));
            m.put(22, icons.button(p, "admin", "permission", Material.TRIPWIRE_HOOK, v), (pl, t) -> set(pl, id, "permission", k.permission == null));
            m.put(23, icons.button(p, "admin", "sell", Material.CHEST_MINECART, v), (pl, t) -> set(pl, id, "bundle.sell", !k.bundle.sell));
            m.put(24, icons.button(p, "admin", "bundle-price", Material.GOLD_NUGGET, v), (pl, t) -> ask(pl, id, "ask.price", "bundle.price", AdminMenu::sum));
            m.put(25, icons.button(p, "admin", "bundle", Material.ENDER_CHEST, v), (pl, t) -> plugin.claims().bundles(pl.getUniqueId(), pl.getName(), id, 1));
            m.put(31, icons.button(p, "admin", "preview", Material.ENDER_EYE, v), (pl, t) -> plugin.menus().preview(pl, id));
            m.put(44, icons.button(p, "admin", "delete", Material.BARRIER, v), (pl, t) -> {
                if (t.isShiftClick()) {
                    delete(pl, id);
                }
            });
        }, "kit", id);
    }

    private static Object sum(String text) {
        return text.matches("\\d{1,9}([.,]\\d{1,2})?") ? Double.parseDouble(text.replace(',', '.')) : null;
    }

    private void ask(Player p, String id, String question, String setting, Function<String, Object> read) {
        plugin.menuListener().ask(p, question, text -> {
            Object value = read.apply(text);
            if (value == null) {
                plugin.messages().send(p, "admin.not-understood");
                edit(p, id);
            } else {
                set(p, id, setting, value);
            }
        });
    }

    /** The files are moved away, not deleted. */
    public void delete(Player p, String id) {
        delete(id, ok -> {
            plugin.messages().send(p, ok ? "admin.deleted" : "admin.not-saved", "kit", id);
            plugin.sched().entity(p, () -> open(p));
        });
    }

    /** @param then told off the server threads */
    public void delete(String id, Consumer<Boolean> then) {
        plugin.read(() -> {
            boolean ok = true;
            try {
                keep(plugin.kits().file(id), true);
                keep(plugin.kits().itemsFile(id), true);
            } catch (IOException e) {
                plugin.getLogger().severe("The kit " + id + " could not be deleted: " + e.getMessage());
                ok = false;
            }
            plugin.kits().load();
            then.accept(ok);
        });
    }

    /** old/kits/NAME-TIME.yml: whatever is written over or taken away. */
    private void keep(File file, boolean move) throws IOException {
        if (!file.exists()) {
            return;
        }
        File to = new File(plugin.getDataFolder(), "old/" + file.getParentFile().getName() + "/" + file.getName().replace(".yml", "") + "-" + System.currentTimeMillis() + ".yml");
        Files.createDirectories(to.getParentFile().toPath());
        if (move) {
            Files.move(file.toPath(), to.toPath());
        } else {
            Files.copy(file.toPath(), to.toPath());
        }
    }

    // ---------------------------------------------------------------- the items

    /** The inventory a player gets, as copies. */
    public void items(Player p, String id) {
        Kit k = plugin.kits().get(id);
        if (k == null || k.version == null) {
            plugin.messages().send(p, k == null ? "kit.unknown" : "kit.broken");
            return;
        }
        Version version = k.version;
        plugin.read(() -> {
            List<Kits.Slot> slots;
            try {
                slots = plugin.kits().slots(id);
            } catch (IOException | InvalidConfigurationException e) {
                plugin.messages().send(p, "kit.broken");
                return;
            }
            Map<Integer, Cell> cells = new LinkedHashMap<>();
            for (int i = 0; i < slots.size(); i++) {
                Kits.Slot s = slots.get(i);
                ItemStack shown = i < version.entries.size() ? version.entries.get(i).item() : null;
                int at = s.slot >= 0 && s.slot < 41 && !cells.containsKey(s.slot) ? s.slot : free(cells);
                if (at >= 0) {
                    cells.put(at, new Cell(s.item, s.amount, shown));
                }
            }
            plugin.sched().entity(p, () -> editor(p, id, cells));
        });
    }

    private static int free(Map<Integer, Cell> cells) {
        for (int i = 9; i < 45; i++) {
            if (!cells.containsKey(i % 36)) {
                return i % 36;
            }
        }
        return -1;
    }

    private void editor(Player p, String id, Map<Integer, Cell> cells) {
        int[] held = {-1};
        show(p, "admin-items", 6, m -> {
            Icons icons = plugin.icons();
            for (int slot = 0; slot < 41; slot++) {
                int at = slot;
                Cell c = cells.get(slot);
                ItemStack shown = c == null ? icons.button(p, "admin", slot < 36 ? "free" : slot < 40 ? "free-armour" : "free-hand", slot < 36 ? Material.LIGHT_GRAY_STAINED_GLASS_PANE : Material.LIGHT_BLUE_STAINED_GLASS_PANE)
                        : c.shown == null ? icons.button(p, "admin", "unknown", Material.BARRIER) : c.shown.clone();
                m.put(Menus.place(slot), held[0] == slot ? Icons.glow(shown) : shown, (pl, t) -> {
                    if (t.isRightClick()) {
                        cells.remove(at);
                        held[0] = -1;
                    } else if (held[0] < 0) {
                        held[0] = cells.containsKey(at) ? at : -1;
                    } else { // two clicks change places
                        Cell a = cells.remove(held[0]);
                        Cell b = cells.remove(at);
                        if (a != null) {
                            cells.put(at, a);
                        }
                        if (b != null && held[0] != at) {
                            cells.put(held[0], b);
                        }
                        held[0] = -1;
                    }
                });
            }
            icons.fill(m, p, "filler", 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53);
            m.put(45, icons.button(p, "admin", "discard", Material.ARROW), (pl, t) -> edit(pl, id));
            m.put(47, icons.button(p, "admin", "carried", Material.HOPPER), (pl, t) -> {
                cells.clear();
                carried(pl).forEach(s -> cells.put(s.slot, new Cell(s.item, 1, (ItemStack) s.item)));
                held[0] = -1;
            });
            m.put(49, icons.button(p, "admin", "save", Material.LIME_DYE, "count", String.valueOf(cells.size())), (pl, t) -> save(pl, id, cells));
            m.onOffer((pl, item) -> {
                int at = free(cells);
                if (at >= 0) {
                    cells.put(at, new Cell(item, 1, item));
                }
            });
        }, "kit", id);
    }

    private void save(Player p, String id, Map<Integer, Cell> cells) {
        List<Kits.Slot> slots = new ArrayList<>();
        cells.keySet().stream().sorted().forEach(at -> slots.add(new Kits.Slot(at, cells.get(at).item, cells.get(at).amount)));
        String text = Kits.text(slots);
        p.closeInventory();
        plugin.read(() -> {
            try {
                keep(plugin.kits().itemsFile(id), false);
                SafeFile.write(plugin.kits().itemsFile(id), text);
            } catch (IOException e) {
                plugin.getLogger().severe("items/" + id + ".yml could not be written: " + e.getMessage());
                plugin.messages().send(p, "admin.not-saved");
                return;
            }
            plugin.kits().load();
            plugin.messages().send(p, "admin.items-saved", "kit", id, "count", String.valueOf(slots.size()));
            plugin.sched().entity(p, () -> edit(p, id));
        });
    }
}
