package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.util.Messages;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The menus of /enchant: the info menu for everyone and the admin menu with all books. {@link #install()} puts them on the command. */
public final class Menus {

    private final EnchantFyPlugin plugin;
    private final InfoMenu info;
    private final AdminMenu admin;

    public Menus(EnchantFyPlugin plugin) {
        this.plugin = plugin;
        this.info = new InfoMenu(plugin, this);
        this.admin = new AdminMenu(plugin, this);
    }

    /** /enchant alone opens the info menu, /enchant admin the books. */
    public void install() {
        plugin.command().root((s, a) -> {
            if (s instanceof Player p && p.hasPermission("enchantfy.use")) {
                info.open(p);
            } else {
                plugin.messages().sendList(s, "command.help");
                if (s.hasPermission("enchantfy.admin")) {
                    plugin.messages().sendList(s, "command.admin-help");
                }
            }
        });
        plugin.command().register("admin", AdminMenu.PERMISSION, (s, a) -> {
            if (s instanceof Player p) {
                admin.open(p, category(a.length > 0 ? a[0] : ""), 0);
            } else {
                plugin.messages().send(s, "command.players-only");
            }
        });
    }

    public InfoMenu info() {
        return info;
    }

    public AdminMenu admin() {
        return admin;
    }

    static AdminMenu.Category category(String word) {
        try {
            return AdminMenu.Category.valueOf(word.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return AdminMenu.Category.ALL;
        }
    }

    /** "X", "1/4", and the word for the whole Mending instead of nothing. */
    String level(EnchantType t, int level) {
        String l = plugin.names().level(t, level);
        return l.isEmpty() ? plugin.messages().raw("gui.full", "full") : l;
    }

    /** Where it goes, in words: gui.goes.ID, otherwise from its items of config.yml (gui.items.*). */
    String goes(EnchantType t) {
        Messages m = plugin.messages();
        String own = m.raw("gui.goes." + t.id(), null);
        if (own != null) {
            return own;
        }
        if (t.items().isEmpty()) {
            return m.raw("gui.goes.game", "-");
        }
        return words(t.items(), k -> m.raw("gui.items." + k, null), m.raw("gui.items.separator", ", "));
    }

    /** [_PICKAXE, _SHOVEL] -> "pickaxes, shovels": the key of a word is the item type in lower case without the leading _. */
    static String words(List<String> items, java.util.function.Function<String, String> word, String separator) {
        List<String> out = new ArrayList<>();
        for (String raw : items) {
            String key = raw.trim().toLowerCase(Locale.ROOT);
            key = key.equals("*") ? "any" : key.startsWith("_") ? key.substring(1) : key;
            String w = word.apply(key);
            String shown = w != null ? w : raw.trim().toLowerCase(Locale.ROOT).replace('_', ' ').trim();
            if (!out.contains(shown)) {
                out.add(shown);
            }
        }
        return String.join(separator, out);
    }
}
