package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.economy.Economy;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Prices and the one way to buy a core. */
public final class Shop {

    private final BossFyPlugin plugin;
    private final Claims claims;
    private final Cores cores;

    Shop(BossFyPlugin plugin, Claims claims, Cores cores) {
        this.plugin = plugin;
        this.claims = claims;
        this.cores = cores;
    }

    public Economy economy(String currency) {
        return plugin.economy().resolve(currency);
    }

    /** What is really taken: a currency without fractions rounds up. */
    public double price(Cores.Core c, Economy e) {
        return e != null && e.whole() ? Math.ceil(c.price) : c.price;
    }

    public String price(Cores.Core c) {
        Economy e = economy(c.currency);
        return money(e, price(c, e));
    }

    public String money(Economy e, double amount) {
        double v = e != null && e.whole() ? Math.floor(amount) : amount;
        String s = String.format(Locale.ROOT, v == Math.rint(v) ? "%,.0f" : "%,.2f", v).replace(',', ' ');
        String format = plugin.getConfig().getString("economy.format." + (e == null ? "vault" : e.id()));
        return (format == null ? "{amount}" : format).replace("{amount}", s);
    }

    /** On the thread of the player. @param after redraws a menu, may be null */
    public void buy(Player p, Cores.Core c, Runnable after) {
        String problem = null;
        Economy e = c == null ? null : economy(c.currency);
        if (!p.hasPermission("bossfy.buy")) {
            problem = "no-permission";
        } else if (c == null || !c.sold || !plugin.getConfig().getBoolean("cores.shop")) {
            problem = "not-sold";
        } else if (e == null) {
            problem = "no-economy";
        }
        if (problem != null) {
            plugin.messages().send(p, "shop." + problem);
            if (after != null) {
                after.run();
            }
            return;
        }
        double price = price(c, e);
        claims.buy(p, cores.item(c, 1), price, e, "shop.source", bad -> {
            if (bad == null) {
                plugin.messages().send(p, "shop.bought", "core", cores.name(c), "price", money(e, price));
            } else if (!bad.equals("busy")) {
                plugin.messages().send(p, "shop." + bad, "missing", money(e, Math.max(0, price - e.balance(p))));
            }
            if (after != null) {
                after.run();
            }
        });
    }
}
