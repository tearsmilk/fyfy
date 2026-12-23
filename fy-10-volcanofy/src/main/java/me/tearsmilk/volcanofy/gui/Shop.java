package me.tearsmilk.volcanofy.gui;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.economy.Economy;
import me.tearsmilk.volcanofy.loot.Seeds;
import me.tearsmilk.volcanofy.util.Params;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Prices and the one way to buy a seed. */
public final class Shop {

    private final VolcanoFyPlugin plugin;

    Shop(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** shop.enabled, and there is something on sale. */
    public boolean open() {
        return plugin.getConfig().getBoolean("shop.enabled") && plugin.loot().seeds().all().stream().anyMatch(s -> s.sold);
    }

    public Economy economy(String currency) {
        return plugin.economy().resolve(currency);
    }

    /** What is really taken: a currency without fractions rounds up. */
    double price(Seeds.Seed s, Economy e) {
        return e != null && e.whole() ? Math.ceil(s.price) : s.price;
    }

    public String price(Seeds.Seed s) {
        Economy e = economy(s.currency);
        return money(e, price(s, e));
    }

    public String money(Economy e, double amount) {
        double v = e != null && e.whole() ? Math.floor(amount) : amount;
        String s = String.format(Locale.ROOT, v == Math.rint(v) ? "%,.0f" : "%,.2f", v).replace(',', ' ');
        String format = Params.local(plugin.getConfig(), "economy.format." + (e == null ? "vault" : e.id()), "{amount}");
        return format.replace("{amount}", s);
    }

    /** What the seed is called, with its colours. */
    String name(Seeds.Seed s) {
        return plugin.loot().seeds().item(s, 1).getItemMeta().getDisplayName();
    }

    /**
     * On the thread of the player.
     *
     * @param id a kind or "random"
     * @param after redraws a menu, may be null
     */
    public void buy(Player p, String id, Runnable after) {
        Runnable then = after == null ? () -> {} : after;
        // looked up now and not when the menu was drawn: a reload may have changed the price
        Seeds.Seed s = plugin.loot().seeds().get(id);
        Economy e = s == null ? null : economy(s.currency);
        String problem = !p.hasPermission("volcanofy.buy") ? "no-permission" : s == null || !s.sold || !open() ? "not-sold" : e == null ? "no-economy" : null;
        if (problem != null) {
            plugin.messages().send(p, "shop." + problem);
            then.run();
            return;
        }
        double price = price(s, e);
        String name = name(s);
        plugin.loot().claims().buy(p, plugin.loot().seeds().item(s, 1), price, e, "shop.source", bad -> {
            if (bad == null) {
                plugin.messages().send(p, "shop.bought", "seed", name, "price", money(e, price));
            } else if (!bad.equals("busy")) {
                plugin.messages().send(p, "shop." + bad, "missing", money(e, Math.max(0, price - e.balance(p))));
            }
            then.run();
        });
    }
}
