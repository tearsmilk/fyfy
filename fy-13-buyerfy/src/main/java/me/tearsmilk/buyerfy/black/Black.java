package me.tearsmilk.buyerfy.black;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.WeekClock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.sell.DailyDeal;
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
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The black market: buys as much as somebody brings, but pays less and less for the same goods. Once a week everybody gets
 * other goods, his own ones with his own prices, and starts anew. The whole module is in this package, with its own files:
 * black.yml, black_LANGUAGE.yml and black.log.
 */
public final class Black {

    static final long DAY = 86_400_000L;
    private final BuyerFyPlugin plugin;
    private final Till till;
    private final Files files;
    private final BlackMenu menu;
    private volatile BlackRules rules;

    private Black(BuyerFyPlugin plugin) {
        this.plugin = plugin;
        this.till = new Till(plugin, "black.log", "last-black");
        this.files = new Files(plugin, "black");
        this.menu = new BlackMenu(plugin, this);
    }

    /** In onEnable, after the settings and the economy are there. */
    public static Black start(BuyerFyPlugin plugin) {
        Black b = new Black(plugin);
        b.reload();
        b.tick(false);
        b.till.start();
        plugin.sched().globalTimer(() -> b.tick(false), 20L);
        return b;
    }

    public void close() {
        till.close();
    }

    public void reload() {
        if (files.reload()) {
            List<String> problems = new ArrayList<>();
            rules = BlackRules.read(files.settings(), k -> Goods.item(k) != null, problems);
            problems.forEach(p -> plugin.getLogger().warning("black.yml, " + p));
        }
    }

    public boolean move(UUID from, UUID to) {
        return till.move(from, to);
    }

    // ---------------------------------------------------------------- the week

    /** Every second. @param force an admin wants other goods now; the next change is on the usual day. @return false when it did not work */
    private boolean tick(boolean force) {
        long now = Clock.now();
        SaleBook.Round r = book().round();
        if (!rules.enabled || !force && r.id > 0 && now < r.end) {
            return true;
        }
        try {
            book().begin(now, new WeekClock(rules.day, rules.time, DailyDeal.zone(plugin.getConfig().getString("time-zone", ""))).next(now));
            plugin.getLogger().info("Black market: week " + book().round().id + " has begun, everybody has new goods");
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("black.log cannot be written: " + e.getMessage());
            return false;
        }
    }

    /** Milliseconds until the next week. */
    long rest(long now) {
        return Math.max(0, book().round().end - now);
    }

    List<BlackRules.Good> goods(UUID player, BlackRules.Category c) {
        return rules.goods(book().roll(player), book().round().id, c);
    }

    /** Everything that may come up here. */
    public Set<String> keys() {
        return rules.keys();
    }

    private BlackRules.Good good(UUID player, String key) {
        return rules.good(book().roll(player), book().round().id, key);
    }

    /** What he gets for so many now. */
    double sum(Player p, BlackRules.Good g, long amount) {
        return rules.sum(g, book().sold(p.getUniqueId(), g.key).earned, amount, plugin.stages().multiplier(p, Goods.material(g.key), g.key, (int) amount));
    }

    Economy economy() {
        return plugin.economy().resolve(currency());
    }

    private String currency() {
        return files.settings().getString("currency", "");
    }

    BlackRules rules() {
        return rules;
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
     * @param round the one he has seen
     * @param wish  how many, fewer when he has fewer
     */
    void sell(Player p, String key, long round, int wish) {
        if (!rules.enabled || !till.may(p)) {
            return;
        }
        BlackRules.Good g = good(p.getUniqueId(), key);
        if (g == null || round != book().round().id) {
            refuse(p, "changed");
            return;
        }
        int amount = Math.min(wish, Goods.count(p, key));
        if (amount < 1) {
            refuse(p, "none", "item", files.name(key));
            return;
        }
        double sum = sum(p, g, amount);
        if (sum < 1) {
            refuse(p, "too-few", "item", files.name(key), "amount", String.valueOf(amount));
            return;
        }
        till.sell(p, key, round, amount, sum, currency(), economy -> {
            texts().send(p, "sold", "item", files.name(key), "amount", String.valueOf(amount), "price", plugin.money(economy, sum), "next", plugin.money(economy, sum(p, g, BlackRules.STACK)));
            plugin.dailyDeal().sold(p, Goods.material(key), key, sum, currency(), amount);
        });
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

    /** /buyer black [refresh]. */
    public void command(CommandSender s, String[] args) {
        if (args.length < 2) {
            if (s instanceof Player) {
                open((Player) s);
            } else {
                texts().send(s, "info", "round", String.valueOf(book().round().id), "time", time(rest(Clock.now())));
            }
        } else if (!s.hasPermission("buyerfy.admin")) {
            plugin.messages().send(s, "general.no-permission");
        } else if (!args[1].equalsIgnoreCase("refresh")) {
            texts().send(s, "usage");
        } else if (!rules.enabled) {
            texts().send(s, "off");
        } else if (tick(true)) {
            plugin.getLogger().info(s.getName() + " has given everybody new goods on the black market");
            texts().send(s, "refreshed", "round", String.valueOf(book().round().id));
        } else {
            plugin.messages().send(s, "sell.failed");
        }
    }

    public List<String> complete(CommandSender s, String[] args) {
        return args.length == 2 && s.hasPermission("buyerfy.admin") && "refresh".startsWith(args[1].toLowerCase(Locale.ROOT)) ? Collections.singletonList("refresh") : Collections.<String>emptyList();
    }

    /**
     * black_time, black_seconds, black_round; of a player black_price_KEY (for 64), black_sold_KEY, black_earned_KEY; of all
     * players black_total_KEY, black_total_earned_KEY. @return null when there is no such
     */
    public String placeholder(OfflinePlayer p, String params) {
        String what = params.toLowerCase(Locale.ROOT);
        long rest = rest(Clock.now());
        switch (what) {
            case "time":
                return time(rest);
            case "seconds":
                return String.valueOf(rest / 1000);
            case "round":
                return String.valueOf(book().round().id);
            default:
        }
        for (String one : new String[] {"total_earned_", "total_", "price_", "sold_", "earned_"}) {
            if (what.startsWith(one)) {
                String key = what.substring(one.length()).toUpperCase(Locale.ROOT);
                if (one.startsWith("total")) {
                    SaleBook.Tally all = book().total(key, 0);
                    return one.equals("total_") ? String.valueOf(all.amount) : BuyerFyPlugin.number(all.earned);
                }
                if (p == null) {
                    return "-";
                }
                SaleBook.Tally his = book().sold(p.getUniqueId(), key);
                BlackRules.Good g = one.equals("price_") ? good(p.getUniqueId(), key) : null;
                return one.equals("sold_") ? String.valueOf(his.amount) : one.equals("earned_") ? BuyerFyPlugin.number(his.earned)
                        : g == null ? "-" : BuyerFyPlugin.number(rules.sum(g, his.earned, BlackRules.STACK, 1));
            }
        }
        return null;
    }

    /** "3 д. 4 ч. 44 мин.", on the last day with seconds. */
    String time(long millis) {
        String[] units = texts().raw("units", "d|h|min|s").split("\\|");
        long s = (millis + 999) / 1000;
        long[] n = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 4 && i < units.length; i++) {
            if (i == 3 ? n[0] == 0 : n[i] > 0 || out.length() > 0) {
                out.append(out.length() > 0 ? " " : "").append(n[i]).append(' ').append(units[i]);
            }
        }
        return out.toString();
    }
}
