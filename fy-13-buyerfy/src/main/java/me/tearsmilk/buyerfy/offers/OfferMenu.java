package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.gui.Menu;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** The page of the special offers. Looks come from offers.yml (menu), texts from offers_LANGUAGE.yml. */
final class OfferMenu {

    private static final int ROWS = 6;
    private final BuyerFyPlugin plugin;
    private final Offers offers;

    OfferMenu(BuyerFyPlugin plugin, Offers offers) {
        this.plugin = plugin;
        this.offers = offers;
    }

    void open(Player p) {
        offers.book().seen(p.getUniqueId());
        plugin.menuListener().open(p, new Menu(Messages.format(p, offers.texts().raw("menu.title", "")), ROWS, true, m -> draw(m, p)));
    }

    private void draw(Menu m, Player p) {
        YamlConfiguration y = offers.settings();
        panes(m, y, "menu.frame", Material.WHITE_STAINED_GLASS_PANE);
        panes(m, y, "menu.side", Material.RED_STAINED_GLASS_PANE);
        UUID id = p.getUniqueId();
        long round = offers.book().round().id;
        offers.book().seen(id); // the round may have changed while the page is open
        List<Integer> slots = y.getIntegerList("menu.goods");
        double multiplier = offers.multiplier(p);
        Economy economy = offers.economy();
        int i = 0;
        for (OfferRules.Good g : offers.goods(id)) {
            if (i < slots.size()) {
                good(m, p, slots.get(i++), g, round, offers.left(id, g), multiplier, economy);
            }
        }
        long hours = Math.max(1, Math.round((offers.book().round().end - offers.book().round().start) / 3_600_000D));
        m.put(y.getInt("menu.clock.slot", 49), item(p, icon(y, "menu.clock.item", Material.CLOCK), "menu.clock.name", "menu.clock.lore", "hours", String.valueOf(hours), "time", Offers.clock(offers.rest(Clock.now()))), null);
        m.put(y.getInt("menu.back.slot", 53), item(p, icon(y, "menu.back.item", Material.ARROW), "menu.back.name", "menu.back.lore"), (x, t) -> plugin.menus().open(x));
    }

    private void good(Menu m, Player p, int slot, OfferRules.Good g, long round, int left, double multiplier, Economy economy) {
        String color = "&" + g.tier.color;
        String tier = offers.texts().raw("tiers." + g.tier.id, g.tier.id);
        int many = Math.min(g.tier.bulk, left);
        String one = left == 0 ? "" : line("menu.good.one", color, price(g, 1, multiplier, economy), 1);
        String more = many < 2 ? "" : line("menu.good.many", color, price(g, many, multiplier, economy), many);
        String over = left > 0 ? "" : line("menu.good.over", color, "", 0);
        ItemStack icon = item(p, new ItemStack(Material.valueOf(g.key)), "menu.good.name", "menu.good.lore", "color", color, "item", offers.name(g.key), "tier", tier, "left", String.valueOf(left),
                "limit", String.valueOf(g.tier.limit), "one", one, "many", more, "over", over);
        m.put(slot, icon, (x, t) -> {
            if (t.isLeftClick()) {
                offers.sell(x, g.key, round, 1);
            } else if (many >= 2) {
                offers.sell(x, g.key, round, g.tier.bulk);
            }
        });
    }

    private String price(OfferRules.Good g, int amount, double multiplier, Economy economy) {
        return plugin.money(economy, OfferRules.sum(g.price, amount, multiplier));
    }

    private String line(String path, String color, String price, int amount) {
        return offers.texts().raw(path, "").replace("{color}", color).replace("{price}", price).replace("{amount}", String.valueOf(amount));
    }

    private static ItemStack icon(YamlConfiguration y, String path, Material usual) {
        Material m = Material.matchMaterial(y.getString(path, ""));
        return new ItemStack(m == null || !m.isItem() ? usual : m);
    }

    private static void panes(Menu m, YamlConfiguration y, String path, Material usual) {
        ItemStack pane = icon(y, path + ".item", usual);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            pane.setItemMeta(meta);
        }
        y.getIntegerList(path + ".slots").forEach(slot -> m.put(slot, pane, null));
    }

    /** A line that is nothing but {word} disappears when there is nothing to say. */
    private ItemStack item(Player p, ItemStack icon, String name, String lore, String... values) {
        List<String> out = new ArrayList<>();
        for (String line : offers.texts().rawList(lore)) {
            boolean empty = false;
            for (int i = 0; i + 1 < values.length; i += 2) {
                empty |= line.equals("{" + values[i] + "}") && values[i + 1].isEmpty();
            }
            if (!empty) {
                out.add(Messages.format(p, line, values));
            }
        }
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Messages.format(p, offers.texts().raw(name, ""), values));
            meta.setLore(out.isEmpty() ? Collections.<String>emptyList() : out);
            meta.addItemFlags(ItemFlag.values());
            icon.setItemMeta(meta);
        }
        return icon;
    }
}
