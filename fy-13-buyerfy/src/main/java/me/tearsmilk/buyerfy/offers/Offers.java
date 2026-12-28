package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.till.Files;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.till.SaleBook;
import me.tearsmilk.buyerfy.till.Till;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Special offers: precious goods that change every few hours. Every player has his own ones with his own prices, and can
 * sell only so many of each. The whole module is in this package, with its own files: offers.yml, offers_LANGUAGE.yml and
 * offers.log.
 */
public final class Offers {

    private final BuyerFyPlugin plugin;
    private final Till till;
    private final Files files;
    private final OfferMenu menu;
    private volatile OfferRules rules;

    private Offers(BuyerFyPlugin plugin) {
        this.plugin = plugin;
        this.till = new Till(plugin, "offers.log", "last-offer");
        this.files = new Files(plugin, "offers");
        this.menu = new OfferMenu(plugin, this);
    }

    /** In onEnable, after the settings and the economy are there. */
    public static Offers start(BuyerFyPlugin plugin) {
        Offers o = new Offers(plugin);
        o.reload();
        o.tick();
        o.till.start();
        plugin.sched().globalTimer(o::tick, 20L);
        return o;
    }

    public void close() {
        till.close();
    }

    public void reload() {
        if (files.reload()) {
            List<String> problems = new ArrayList<>();
            rules = OfferRules.read(files.settings(), k -> Goods.item(k) != null, problems);
            problems.forEach(p -> plugin.getLogger().warning("offers.yml, " + p));
        }
    }

    // ---------------------------------------------------------------- the round

    /** Every second. */
    private void tick() {
        try {
            if (rules.enabled && book().tick(rules.period, Clock.now(), false)) {
                plugin.getLogger().info("Special offers: round " + book().round().id + " has begun, everybody has new goods");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("offers.log cannot be written: " + e.getMessage());
        }
    }

    /** Milliseconds until the next round. */
    public long rest(long now) {
        return Math.max(0, book().round().end - now);
    }

    public List<OfferRules.Good> goods(UUID player) {
        return rules.goods(book().roll(player), book().round().id);
    }

    /** Everything that may come up here. */
    public Set<String> keys() {
        return rules.tiers.values().stream().flatMap(t -> t.items.stream()).map(i -> i.key).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    int left(UUID player, OfferRules.Good g) {
        return book().left(player, g.key, g.tier.limit);
    }

    Economy economy() {
        return plugin.economy().resolve(files.settings().getString("currency", ""));
    }

    /** For so many items: some multipliers are only for a number of them. */
    double multiplier(Player p, String key, int amount) {
        return plugin.stages().multiplier(p, Goods.material(key), key, amount);
    }

    SaleBook book() {
        return till.book();
    }

    Files files() {
        return files;
    }

    private Messages texts() {
        return files.texts();
    }

    // ---------------------------------------------------------------- selling

    private void refuse(Player p, String path, String... values) {
        texts().send(p, path, values);
        plugin.sound(p, "refused");
    }

    /**
     * On the thread of the player.
     *
     * @param round the one he has seen: its goods and prices
     * @param wish  how many; fewer when he has fewer or the limit is near
     */
    void sell(Player p, String key, long round, int wish) {
        if (!rules.enabled || !till.may(p)) {
            return;
        }
        UUID id = p.getUniqueId();
        OfferRules.Good g = goods(id).stream().filter(x -> x.key.equals(key)).findFirst().orElse(null);
        if (g == null || round != book().round().id) {
            refuse(p, "changed");
            return;
        }
        int left = left(id, g);
        if (left == 0) {
            refuse(p, "limit", "item", files.name(key), "time", clock(rest(Clock.now())));
            return;
        }
        int amount = Math.min(Math.min(wish, left), Goods.count(p, key));
        if (amount < 1) {
            refuse(p, "none", "item", files.name(key));
            return;
        }
        double sum = OfferRules.sum(g.price, amount, multiplier(p, key, amount));
        String currency = files.settings().getString("currency", "");
        till.sell(p, key, round, amount, sum, currency, economy -> {
            texts().send(p, "sold", "item", files.name(key), "amount", String.valueOf(amount), "price", plugin.money(economy, sum), "left", String.valueOf(left - amount), "limit", String.valueOf(g.tier.limit));
            plugin.dailyDeal().sold(p, Goods.material(key), key, sum, currency, amount);
        });
    }

    public boolean move(UUID from, UUID to) {
        return till.move(from, to);
    }

    // ---------------------------------------------------------------- the way in

    public void open(Player p) {
        String no = p.hasPermission("buyerfy.use") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
        } else if (!rules.enabled) {
            texts().send(p, "off");
        } else {
            menu.open(p);
        }
    }

    /** /buyer offers [refresh]. */
    public void command(CommandSender s, String[] args) {
        if (args.length < 2) {
            if (s instanceof Player) {
                open((Player) s);
            } else {
                texts().send(s, "info", "round", String.valueOf(book().round().id), "time", clock(rest(Clock.now())));
            }
            return;
        }
        if (!s.hasPermission("buyerfy.admin")) {
            plugin.messages().send(s, "general.no-permission");
        } else if (!args[1].equalsIgnoreCase("refresh")) {
            texts().send(s, "usage");
        } else {
            try {
                book().tick(rules.period, Clock.now(), true);
                plugin.getLogger().info(s.getName() + " has begun round " + book().round().id + " of the special offers");
                texts().send(s, "refreshed", "round", String.valueOf(book().round().id));
            } catch (IOException e) {
                plugin.getLogger().warning("offers.log cannot be written: " + e.getMessage());
                plugin.messages().send(s, "sell.failed");
            }
        }
    }

    public List<String> complete(CommandSender s, String[] args) {
        return args.length == 2 && s.hasPermission("buyerfy.admin") && "refresh".startsWith(args[1].toLowerCase(Locale.ROOT)) ? Collections.singletonList("refresh") : Collections.<String>emptyList();
    }

    /** offers_time, offers_seconds, offers_round, offers_left_KEY, offers_price_KEY. @return null when there is no such */
    public String placeholder(OfflinePlayer p, String params) {
        String what = params.toLowerCase(Locale.ROOT);
        long wait = rest(Clock.now());
        switch (what) {
            case "time":
                return clock(wait);
            case "seconds":
                return String.valueOf(wait / 1000);
            case "round":
                return String.valueOf(book().round().id);
            default:
        }
        int at = what.indexOf('_');
        String key = at < 0 ? "" : what.substring(at + 1).toUpperCase(Locale.ROOT);
        boolean left = what.startsWith("left_");
        if (!left && !what.startsWith("price_")) {
            return null;
        }
        OfferRules.Good g = p == null ? null : goods(p.getUniqueId()).stream().filter(x -> x.key.equals(key)).findFirst().orElse(null);
        return g == null ? left ? "0" : "-" : left ? String.valueOf(left(p.getUniqueId(), g)) : BuyerFyPlugin.number(OfferRules.sum(g.price, 1, 1));
    }

    // ---------------------------------------------------------------- texts

    /** 08:10:46 */
    static String clock(long millis) {
        long s = (millis + 999) / 1000;
        return String.format("%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
}
