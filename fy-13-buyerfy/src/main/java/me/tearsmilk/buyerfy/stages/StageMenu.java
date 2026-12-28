package me.tearsmilk.buyerfy.stages;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.gui.Icons;
import me.tearsmilk.buyerfy.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** The page of the trade stages: a snake of 29 stages from the top left to the bottom right. */
final class StageMenu {

    private final BuyerFyPlugin plugin;
    private final Stages stages;

    StageMenu(BuyerFyPlugin plugin, Stages stages) {
        this.plugin = plugin;
        this.stages = stages;
    }

    void open(Player p) {
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "stages"), 6, false, m -> draw(m, p)));
    }

    private String line(String key, String def, String... values) {
        String text = me.tearsmilk.buyerfy.util.Messages.plurals(plugin.messages().raw(key, def), values);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    private void draw(Menu m, Player p) {
        Icons icons = plugin.icons();
        icons.panes(m, p, "stages.accent", Material.RED_STAINED_GLASS_PANE, 1, 2, 6, 7);
        icons.panes(m, p, "stages.corner", Material.WHITE_STAINED_GLASS_PANE, 3, 4, 5);
        icons.panes(m, p, "stages.dark", Material.GRAY_STAINED_GLASS_PANE, 18, 19, 42, 43, 44);
        icons.panes(m, p, "stages.middle", Material.LIGHT_GRAY_STAINED_GLASS_PANE, 20, 21, 22, 23, 39, 40, 41);
        icons.panes(m, p, "stages.light", Material.WHITE_STAINED_GLASS_PANE, 24, 25, 37, 38);
        m.put(icons.slot("stages", "back", 0), icons.button(p, "stages", "back", Material.ARROW), (pl, t) -> plugin.menus().open(pl));
        m.put(icons.slot("stages", "info", 8), icons.button(p, "stages", "info", Material.WRITABLE_BOOK, "buffs", buffs(p)), null);
        StageRules r = stages.rules();
        StageBook.State s = stages.book().state(p.getUniqueId());
        Economy e = plugin.economy().resolve("");
        for (int i = 0; i < r.stages.size(); i++) {
            StageBook.Stage st = r.stages.get(i);
            String state;
            String look;
            Menu.Click click = null;
            if (i < s.done && s.claimed(i)) {
                look = "claimed";
                state = line("stages.state-claimed", "");
            } else if (i < s.done) {
                look = "ready";
                state = line("stages.state-ready", "");
                int stage = i;
                click = (pl, t) -> stages.claim(pl, stage);
            } else if (i == s.done) {
                look = "active";
                state = line("stages.state-active", "", "progress", BuyerFyPlugin.number(Math.floor(s.progress)), "sum", BuyerFyPlugin.number(st.sum));
            } else {
                look = "locked";
                state = line("stages.state-locked", "");
            }
            ItemStack icon = icons.button(p, "stages", look, look.equals("claimed") ? Material.GOLD_INGOT : Material.GOLD_NUGGET, "stage", String.valueOf(i + 1),
                    "sum", plugin.money(e, st.sum), "what", st.category == null ? line("stages.any", "любыми товарами") : st.category.text, "state", state.replace("\\n", "\n"),
                    "rewards", rewards(r.rewards.get(i)));
            if (look.equals("claimed") || look.equals("ready")) {
                icon = Icons.glow(icon);
            }
            m.put(StageRules.slot(i), icon, click);
        }
    }

    private String rewards(List<StageRules.Reward> all) {
        StringBuilder b = new StringBuilder();
        for (StageRules.Reward w : all) {
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.reward-line", "{#soft}- {#text}{reward}", "reward", w.text));
            for (String option : w.randomTexts) {
                b.append('\n').append(line("stages.reward-option", "{#soft}   - {#text}{reward}", "reward", option));
            }
        }
        return b.toString();
    }

    /** "Мои множители" of the info book. */
    private String buffs(Player p) {
        StageRules r = stages.rules();
        StringBuilder b = new StringBuilder();
        for (StageBook.Buff x : stages.book().buffs(p.getUniqueId())) {
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.buff-line", "{#soft}- {#text}{level} ур. (+{percent}%) {scope}: ещё {stacks} ст.", "level", roman(x.level),
                    "percent", BuyerFyPlugin.number(r.percent(x.level)), "scope", x.scope.isEmpty() ? line("stages.buff-all", "на всё") : line("stages.buff-category", "на {category}", "category", x.scope),
                    "stacks", String.valueOf((x.items + 63) / 64)));
        }
        StageBook.Perks k = stages.book().perks(p.getUniqueId());
        if (k.limit != 0) {
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.perk-limit", "{#soft}- {#text}+{n} предметов к макс. объёму", "n", String.valueOf(k.limit)));
        }
        if (k.trade != 0) {
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.perk-trade", "{#soft}- {#text}+{n} слот для торговли", "n", String.valueOf(k.trade)));
        }
        if (k.offers != 0) {
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.perk-offers", "{#soft}- {#text}+{n} слот особых товаров", "n", String.valueOf(k.offers)));
        }
        if (plugin.trade() != null) {
            int n = plugin.trade().volumeLimitOf(p.getUniqueId());
            b.append(b.length() == 0 ? "" : "\n").append(line("stages.perk-volume", "{#soft}- {#text}Лимит докупки объёма: {n}", "n", String.valueOf(n)));
        }
        return b.length() == 0 ? line("stages.buffs-none", "{#soft}- нет") : b.toString();
    }

    static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }
}
