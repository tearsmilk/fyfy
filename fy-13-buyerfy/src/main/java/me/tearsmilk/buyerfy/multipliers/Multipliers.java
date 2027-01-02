package me.tearsmilk.buyerfy.multipliers;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.WeekClock;
import me.tearsmilk.buyerfy.hook.Pebbles;
import me.tearsmilk.buyerfy.multipliers.MultiplierRules.Lot;
import me.tearsmilk.buyerfy.sell.DailyDeal;
import me.tearsmilk.buyerfy.stages.StageBook;
import me.tearsmilk.buyerfy.till.Files;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Sale multipliers: which goods they are for, what a player has, and a shop that sells them for pebbles. The multipliers of
 * the players are kept and used by the stages; this part says which categories goods belong to. Files: multipliers.yml,
 * multipliers_LANGUAGE.yml, multipliers.log.
 */
public final class Multipliers {

    static final int STACK = 64;
    private final BuyerFyPlugin plugin;
    private final MultiplierBook book;
    private final Files files;
    private final MultiplierMenu menu;
    private final Random random = new Random();
    private volatile MultiplierRules rules;

    private Multipliers(BuyerFyPlugin plugin, MultiplierBook book) {
        this.plugin = plugin;
        this.book = book;
        this.files = new Files(plugin, "multipliers");
        this.menu = new MultiplierMenu(plugin, this);
    }

    /** In onEnable, after the stages. */
    public static Multipliers start(BuyerFyPlugin plugin) {
        MultiplierBook book;
        try {
            book = new MultiplierBook(new File(plugin.getDataFolder(), "multipliers.log"), t -> plugin.getLogger().warning(t));
        } catch (IOException e) {
            throw new IllegalStateException("multipliers.log cannot be read or written: " + e.getMessage(), e);
        }
        Multipliers m = new Multipliers(plugin, book);
        m.reload();
        plugin.stages().scopes(key -> m.rules.of(key));
        m.settle();
        plugin.sched().globalTimer(m::settle, 100L); // when the plugin of the pebbles comes later
        return m;
    }

    public void close() {
        book.close();
    }

    public void reload() {
        if (files.reload()) {
            List<String> problems = new ArrayList<>();
            rules = MultiplierRules.read(files.settings(), k -> Goods.item(k) != null, problems);
            problems.forEach(p -> plugin.getLogger().warning("multipliers.yml, " + p));
        }
    }

    public boolean move(UUID from, UUID to) {
        try {
            return book.move(from, to);
        } catch (IOException e) {
            plugin.getLogger().warning("multipliers.log: " + from + " could not move to " + to + ": " + e.getMessage());
            return false;
        }
    }

    MultiplierRules rules() {
        return rules;
    }

    Files files() {
        return files;
    }

    private Messages texts() {
        return files.texts();
    }

    // ---------------------------------------------------------------- goods

    /** What a multiplier is for: the list of its category, or everything that the buyer takes anywhere. */
    Set<String> goods(MultiplierRules.Category c) {
        if (!c.id.equals(MultiplierRules.ALL)) {
            return c.goods;
        }
        Set<String> out = new LinkedHashSet<>(plugin.trade().keys());
        out.addAll(plugin.offers().keys());
        out.addAll(plugin.black().keys());
        return out;
    }

    // ---------------------------------------------------------------- the shop

    private ZoneId zone() {
        return DailyDeal.zone(plugin.getConfig().getString("time-zone", ""));
    }

    private WeekClock week() {
        return new WeekClock(rules.day, rules.time, zone());
    }

    /** The number of the day or week, 0 for what can be bought at any time. */
    long period(String kind) {
        long now = Clock.now();
        return kind.equals("day") ? Instant.ofEpochMilli(now).atZone(zone()).toLocalDate().toEpochDay() : kind.equals("week") ? WeekClock.number(week().week(now)) : 0;
    }

    /** Milliseconds until there is another one. */
    long rest(String kind) {
        long now = Clock.now();
        return (kind.equals("day") ? Instant.ofEpochMilli(now).atZone(zone()).toLocalDate().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli() : week().next(now)) - now;
    }

    boolean bought(UUID player, String kind) {
        return book.bought(player, kind, period(kind));
    }

    /** He still has some of his last random one. */
    boolean busy(UUID player) {
        return plugin.stages().left(player, "random") > 0;
    }

    private void refuse(Player p, String path, String... values) {
        texts().send(p, path, values);
        plugin.sound(p, "refused");
    }

    /**
     * On the thread of the player. The multiplier and the payment are written into two files. The payment is confirmed last;
     * when the server dies before that, he gets his pebbles back and the multiplier goes, see {@link #settle}.
     *
     * @param kind   random, mega, day, week
     * @param period the one he has seen
     */
    void buy(Player p, String kind, long period) {
        UUID id = p.getUniqueId();
        int price = rules.price(kind);
        String no = p.hasPermission("buyerfy.sell") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
        } else if (p.getGameMode() == GameMode.CREATIVE && !plugin.getConfig().getBoolean("sell.in-creative", false)) {
            plugin.messages().send(p, "sell.creative");
        } else if (price <= 0 || p.isDead()) {
            refuse(p, "off");
        } else if (period != period(kind)) {
            refuse(p, "changed");
        } else if (kind.equals("random") && busy(id)) {
            refuse(p, "busy");
        } else if (bought(id, kind)) {
            refuse(p, "bought-already", "time", time(rest(kind)));
        } else if (!Pebbles.ready()) {
            refuse(p, "no-pebbles");
        } else if (Pebbles.count(p) < price) {
            refuse(p, "few", "price", pebbles(price), "has", String.valueOf(Math.max(0, Pebbles.count(p))));
        } else {
            boolean fixed = kind.equals("day") || kind.equals("week");
            Lot lot = fixed ? rules.offer(kind, id, period) : rules.draw(kind, random);
            long hold = Pebbles.hold(p, price, "BuyerFy, multiplier " + kind + ": " + lot);
            if (hold == 0) {
                refuse(p, "failed");
                return;
            }
            boolean ok = false;
            try {
                if (fixed) {
                    book.buy(id, kind, period, hold);
                }
                plugin.stages().grant(id, lot.level, scope(lot.category), (long) lot.stacks * STACK, kind, hold);
                ok = Pebbles.confirm(hold);
            } catch (IOException e) {
                plugin.getLogger().severe("A multiplier of " + p.getName() + " could not be written, he gets his pebbles back: " + e.getMessage());
            }
            if (!ok) {
                Pebbles.release(hold);
            }
            settled(hold, ok);
            if (ok) {
                plugin.getLogger().info(p.getName() + " has bought a multiplier (" + kind + ") for " + price + " pebbles: " + lot);
                texts().send(p, "bought", "category", name(lot.category), "level", roman(lot.level), "percent", BuyerFyPlugin.number(plugin.stages().percent(lot.level)), "stacks", stacks((long) lot.stacks * STACK));
                plugin.sound(p, "sold");
            } else {
                refuse(p, "failed");
            }
        }
    }

    private static String scope(String category) {
        return category.equals(MultiplierRules.ALL) ? "" : category;
    }

    private void settled(long hold, boolean paid) {
        try {
            plugin.stages().settled(hold, paid);
            book.settled(hold, paid);
        } catch (IOException e) {
            plugin.getLogger().warning("The purchase " + hold + " of a multiplier is not finished, the next start does that: " + e.getMessage());
        }
    }

    /** What a crash has left open. The plugin of the pebbles knows whether they were paid; if not, it has given them back. */
    private void settle() {
        Set<Long> open = new LinkedHashSet<>(plugin.stages().pending());
        open.addAll(book.pending());
        if (open.isEmpty() || !Pebbles.ready()) {
            return;
        }
        for (long hold : open) {
            Boolean paid = confirmed(hold);
            plugin.getLogger().info("The server died while a multiplier was bought (payment " + hold + "): " + (paid == null
                    ? "Systematic is too old to say whether it was paid, the multiplier stays. Please update it" : paid ? "it was paid, the multiplier stays" : "it was not paid, the pebbles are back and the multiplier is gone"));
            settled(hold, paid == null || paid);
        }
    }

    /** Null when this version of Systematic cannot tell. By reflection, as everything with it. */
    private static Boolean confirmed(long hold) {
        try {
            Plugin p = Bukkit.getPluginManager().getPlugin("Systematic");
            Class<?> api = Class.forName("me.tearsmilk.systematic" + ".api.Systematic", true, p.getClass().getClassLoader());
            Object pebbles = api.getMethod("pebbles").invoke(null);
            Class<?> type = Class.forName("me.tearsmilk.systematic" + ".api.Pebbles", true, p.getClass().getClassLoader()); // the method of the interface, not of the object
            return (Boolean) type.getMethod("wasConfirmed", long.class).invoke(pebbles, hold);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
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

    /** /buyer multipliers, for an admin also /buyer multipliers give PLAYER CATEGORY LEVEL STACKS. */
    public void command(CommandSender s, String[] a) {
        if (a.length < 2 && s instanceof Player) {
            open((Player) s);
        } else if (!s.hasPermission("buyerfy.admin")) {
            plugin.messages().send(s, "general.no-permission");
        } else if (a.length != 6 || !a[1].equalsIgnoreCase("give") || !rules.categories.containsKey(a[3].toLowerCase(Locale.ROOT)) || !a[4].matches("[123]") || !a[5].matches("[1-9]\\d{0,5}")) {
            texts().send(s, "usage", "categories", String.join(", ", rules.categories.keySet()));
        } else {
            Player p = Bukkit.getPlayerExact(a[2]);
            if (p == null) {
                texts().send(s, "not-here", "player", a[2]);
                return;
            }
            String category = a[3].toLowerCase(Locale.ROOT);
            try {
                plugin.stages().grant(p.getUniqueId(), Integer.parseInt(a[4]), scope(category), Long.parseLong(a[5]) * STACK, "", 0);
                texts().send(s, "given", "player", p.getName(), "category", name(category), "level", roman(Integer.parseInt(a[4])), "stacks", stacks(Long.parseLong(a[5]) * STACK));
            } catch (IOException e) {
                plugin.getLogger().severe("stages.log cannot be written: " + e.getMessage());
                texts().send(s, "failed");
            }
        }
    }

    public List<String> complete(CommandSender s, String[] a) {
        if (!s.hasPermission("buyerfy.admin") || a.length < 2 || a.length > 5) {
            return Collections.emptyList();
        }
        Stream<String> all = a.length == 2 ? Stream.of("give") : a.length == 3 ? Bukkit.getOnlinePlayers().stream().map(Player::getName)
                : a.length == 4 ? rules.categories.keySet().stream() : Stream.of("1", "2", "3");
        return all.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(a[a.length - 1].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
    }

    /** multipliers_left_CATEGORY in whole stacks, multipliers_day, multipliers_week: the category offered. @return null when there is no such */
    public String placeholder(OfflinePlayer p, String params) {
        String what = params.toLowerCase(Locale.ROOT);
        if (p == null || !Arrays.asList("day", "week").contains(what) && !what.startsWith("left_")) {
            return null;
        }
        if (what.startsWith("left_")) {
            String scope = scope(what.substring(5));
            return String.valueOf(plugin.stages().buffs(p.getUniqueId()).stream().filter(b -> b.scope.equals(scope)).mapToLong(b -> b.items).sum() / STACK);
        }
        return rules.price(what) == 0 ? "-" : name(rules.offer(what, p.getUniqueId(), period(what)).category);
    }

    // ---------------------------------------------------------------- texts

    /** His multipliers of a category, the best first. */
    List<StageBook.Buff> mine(UUID player, String category) {
        String scope = scope(category);
        return plugin.stages().buffs(player).stream().filter(b -> b.items > 0 && b.scope.equalsIgnoreCase(scope)).sorted((x, y) -> y.level - x.level).collect(Collectors.toList());
    }

    String name(String category) {
        return texts().raw("categories." + category, category);
    }

    static String roman(int level) {
        return level == 1 ? "I" : level == 2 ? "II" : "III";
    }

    /** "108 стаков", "12 стаков 5 шт.", "5 шт." */
    String stacks(long items) {
        String whole = plural("stacks", items / STACK);
        String rest = texts().raw("pieces", "{count}").replace("{count}", String.valueOf(items % STACK));
        return items % STACK == 0 ? whole : items < STACK ? rest : whole + " " + rest;
    }

    String pebbles(long n) {
        return plural("pebbles", n);
    }

    /** The word for 1, 2-4 and 5: "стак|стака|стаков". */
    private String plural(String path, long n) {
        String[] words = texts().raw(path, "").split("\\|");
        long tens = n % 100;
        int which = n % 10 == 1 && tens != 11 ? 0 : n % 10 >= 2 && n % 10 <= 4 && (tens < 12 || tens > 14) ? 1 : 2;
        return n + " " + words[Math.min(which, words.length - 1)];
    }

    /** "3 д. 4 ч. 44 мин.", below an hour with seconds. */
    String time(long millis) {
        String[] units = texts().raw("units", "d|h|min|s").split("\\|");
        long s = (millis + 999) / 1000;
        long[] n = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 4 && i < units.length; i++) {
            if (i == 3 ? s < 3600 : n[i] > 0 || out.length() > 0) {
                out.append(out.length() > 0 ? " " : "").append(n[i]).append(' ').append(units[i]);
            }
        }
        return out.toString();
    }
}
