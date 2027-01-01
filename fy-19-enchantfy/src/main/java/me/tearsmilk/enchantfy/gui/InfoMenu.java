package me.tearsmilk.enchantfy.gui;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Kind;
import me.tearsmilk.enchantfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /enchant: what the books are, every enchantment, how fusing and Mending work, the rules. Nothing can be taken from it. */
public final class InfoMenu {

    static final int ROWS = 6;
    static final int FUSION = 11;
    static final int ABOUT = 13;
    static final int MENDING = 15;
    static final int RULES = 39;
    static final int HELP = 41;
    static final int CLOSE = 49;
    static final int ADMIN = 51;
    /** Enchantments on rows 2 and 3, at most fourteen. */
    static final int ENCHANT_ROW = 2;
    static final int MOST_ENCHANTS = 14;

    private final EnchantFyPlugin plugin;
    private final Menus menus;

    InfoMenu(EnchantFyPlugin plugin, Menus menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    public void open(Player player) {
        Messages m0 = plugin.messages();
        plugin.menuListener().open(player, new Menu(Messages.format(player, m0.raw("gui.info.title", "EnchantFy")), ROWS, false, menu -> draw(menu, player)));
    }

    private void draw(Menu menu, Player p) {
        Messages m = plugin.messages();
        Look.frame(menu);
        List<EnchantType> all = new ArrayList<>(plugin.registry().all());
        EnchantType sample = all.stream().filter(t -> t.kind() != Kind.MENDING).findFirst().orElse(null);
        int[] chances = sample == null ? new int[] {30, 35, 35} : sample.chances(sample.min()).percent(false);
        String names = String.join(", ", all.stream().filter(t -> t.kind() != Kind.MENDING).map(t -> plugin.names().name(t)).toList());

        ItemStack about = Look.button(m, p, Material.ENCHANTED_BOOK, "info.about", true,
                "book", m.raw("book.name", ""), "enchants", names, "count", String.valueOf(all.size()));
        menu.put(ABOUT, about, null);
        menu.put(FUSION, Look.button(m, p, Material.ANVIL, "info.fusion", false,
                "raise", String.valueOf(chances[0]), "keep", String.valueOf(chances[1]), "lower", String.valueOf(chances[2]),
                "fuse", String.valueOf(plugin.anvilCost("fuse")),
                "apply", String.valueOf(plugin.anvilCost("apply"))), null);
        EnchantType mending = plugin.registry().get("mending");
        if (mending != null) {
            menu.put(MENDING, Look.button(m, p, Material.EXPERIENCE_BOTTLE, "info.mending", true,
                    "name", plugin.names().name(mending), "chances", chanceText(m, mending, usualLevel(mending))), null);
        }
        menu.put(RULES, Look.button(m, p, Material.BARRIER, "info.rules", false), null);
        menu.put(HELP, Look.button(m, p, Material.KNOWLEDGE_BOOK, "info.help", false), (pl, t) -> {
            pl.closeInventory();
            plugin.messages().sendList(pl, "gui.info.help.chat");
        });
        menu.put(CLOSE, Look.button(m, p, Material.OAK_DOOR, "info.close", false), (pl, t) -> pl.closeInventory());
        if (p.hasPermission("enchantfy.admin")) {
            menu.put(ADMIN, Look.button(m, p, Material.COMMAND_BLOCK, "info.admin", false), (pl, t) -> menus.admin().open(pl, AdminMenu.Category.ALL, 0));
        }

        List<EnchantType> shown = all.subList(0, Math.min(MOST_ENCHANTS, all.size()));
        List<Integer> slots = Look.centered(shown.size(), ENCHANT_ROW);
        for (int i = 0; i < shown.size(); i++) {
            menu.put(slots.get(i), enchant(m, p, shown.get(i)), null);
        }
    }

    private ItemStack enchant(Messages m, Player p, EnchantType t) {
        StringBuilder description = new StringBuilder();
        for (String line : plugin.names().description(t)) {
            description.append(description.isEmpty() ? "" : "\n").append(Look.fill(m.raw("gui.info.enchant.description-line", "{line}"), "line", line));
        }
        return Look.button(m, p, material(t), "info.enchant", true,
                "enchant", plugin.names().name(t),
                "description", description.toString(),
                "kind", m.raw("gui.info.kinds." + t.kind().name().toLowerCase(Locale.ROOT), ""),
                "levels", levels(m, t),
                "max", menus.level(t, t.max()),
                "goes", menus.goes(t),
                "chances", chanceText(m, t, usualLevel(t)));
    }

    /** The level whose chances are shown: one that can go both ways when there is one (the lowest never drops). */
    private static int usualLevel(EnchantType t) {
        return t.steps().size() > 2 ? t.steps().get(1) : t.min();
    }

    /** What the icon of an enchantment is. */
    static Material material(EnchantType t) {
        return switch (t.id()) {
            case "looting" -> Material.GOLDEN_SWORD;
            case "fortune" -> Material.DIAMOND;
            case "efficiency" -> Material.GOLDEN_PICKAXE;
            case "sweeping_edge" -> Material.IRON_SWORD;
            case "drill" -> Material.DIAMOND_PICKAXE;
            case "magnet" -> Material.LODESTONE;
            case "autosmelt" -> Material.BLAST_FURNACE;
            case "farmer" -> Material.EXPERIENCE_BOTTLE;
            case "mending" -> Material.ENCHANTED_BOOK;
            default -> Material.BOOK;
        };
    }

    /** "I – X" for a long run of levels, "III → V → VII" otherwise. */
    private String levels(Messages m, EnchantType t) {
        List<Integer> s = t.steps();
        boolean run = s.size() > 3 && s.getLast() - s.getFirst() == s.size() - 1;
        if (run) {
            return Look.fill(m.raw("gui.info.enchant.range", "{from} - {to}"), "from", menus.level(t, s.getFirst()), "to", menus.level(t, s.getLast()));
        }
        List<String> out = new ArrayList<>();
        for (int l : s) {
            out.add(menus.level(t, l));
        }
        return String.join(m.raw("gui.info.enchant.step", " > "), out);
    }

    /** The chances of fusing two books of this level, as one line, or "always works". */
    static String chanceText(Messages m, EnchantType t, int level) {
        int[] c = t.percent(level);
        if (c[0] >= 100) {
            return m.raw("gui.info.sure", "100%");
        }
        return Look.fill(m.raw("gui.info.chances", "{raise}/{keep}/{lower}"), "raise", String.valueOf(c[0]), "keep", String.valueOf(c[1]), "lower", String.valueOf(c[2]));
    }
}
