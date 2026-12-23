package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.economy.Economy;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.loot.Seeds;
import me.tearsmilk.eventyfy.util.Params;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Prices and the one way to buy a seed. */
public final class Shop {

    private final EventyFyPlugin plugin;

    Shop(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** shop.enabled, and there is something on sale. */
    public boolean open() {
        return plugin.getConfig().getBoolean("shop.enabled") && plugin.loot().seeds().all().stream().anyMatch(s -> s.sold);
    }

    /** Which event it calls; null: any. */
    EventType event(Seeds.Seed s) {
        return s.kind != null ? s.kind.event : s.id.startsWith("random_") ? EventType.of(s.id.substring(7)) : null;
    }

    /** Seeds of the kinds of an event that are on sale, cheap ones first. */
    List<Seeds.Seed> seeds(EventType event) {
        List<Seeds.Seed> out = new ArrayList<>();
        for (Seeds.Seed s : plugin.loot().seeds().all()) {
            if (s.sold && s.kind != null && s.kind.event == event) {
                out.add(s);
            }
        }
        out.sort((a, b) -> Double.compare(a.price, b.price));
        return out;
    }

    /** The random seed of an event, or with null the one for any event. Null when it is not on sale. */
    Seeds.Seed random(EventType event) {
        Seeds.Seed s = plugin.loot().seeds().get(event == null ? "random" : "random_" + event.key());
        return s != null && s.sold ? s : null;
    }

    /** Events that are switched on and have something on sale. */
    List<EventType> events() {
        List<EventType> out = new ArrayList<>(plugin.kinds().events());
        out.removeIf(e -> seeds(e).isEmpty() && random(e) == null);
        return out;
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
        String problem = !p.hasPermission("eventyfy.buy") ? "no-permission" : s == null || !s.sold || !open() ? "not-sold" : e == null ? "no-economy" : null;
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
