package me.tearsmilk.buyerfy.stages;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Trade stages and what they give: rewards to take in the menu and perks other parts of the buyer read. The perks are
 * the API for trade, special offers and the black market: {@link #limitBonus}, {@link #tradeSlots}, {@link #offerSlots},
 * {@link #factor} and {@link #consume}.
 */
public final class Stages {

    private final BuyerFyPlugin plugin;
    private final StageBook book;
    private final StageMenu menu;
    private final Random random = new Random();
    private volatile StageRules rules = new StageRules(null);
    /** The multiplier categories of a goods key or material, without "" (everything), which always counts. */
    private volatile java.util.function.Function<String, java.util.Collection<String>> scopes;

    private Stages(BuyerFyPlugin plugin, StageBook book) {
        this.plugin = plugin;
        this.book = book;
        this.menu = new StageMenu(plugin, this);
    }

    public static Stages start(BuyerFyPlugin plugin) {
        try {
            Stages s = new Stages(plugin, new StageBook(new File(plugin.getDataFolder(), "stages.log"), t -> plugin.getLogger().warning(t)));
            s.reload();
            plugin.market().buffs(s::split);
            return s;
        } catch (IOException e) {
            throw new IllegalStateException("stages.log cannot be read: " + e.getMessage(), e);
        }
    }

    /** Untouched entries of the stages.yml of an older jar and what they are now (the limit of gizmos for volume in trade). */
    static final String[][] UPGRADES = {
        {"      - {text: \"20 аметистов\", amethysts: 20}\n      - {text: \"+640 предметов к макс. объёму\", limit: 640}",
            "      - {text: \"+16 к лимиту докупки объёма\", volume-limit: 16}\n      - {text: \"+640 предметов к макс. объёму\", limit: 640}"},
        {"      - {text: \"Незеритовый слиток x2\", item: \"NETHERITE_INGOT 2\"}\n      - {text: \"Множитель II ур. на всё на 200 стаков\", multiplier: {level: 2, stacks: 200}}",
            "      - {text: \"Незеритовый слиток x2\", item: \"NETHERITE_INGOT 2\"}\n      - {text: \"+32 к лимиту докупки объёма\", volume-limit: 32}"},
    };

    /** The text with every untouched old entry replaced; the same object when there is nothing to do. */
    static String upgrade(String text) {
        String out = text.replace("\r\n", "\n");
        boolean changed = false;
        for (String[] u : UPGRADES) {
            if (out.contains(u[0])) {
                out = out.replace(u[0], u[1]);
                changed = true;
            }
        }
        return changed ? out : text;
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "stages.yml");
        if (!file.exists()) {
            plugin.saveResource("stages.yml", false);
        } else {
            try {
                String text = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                String next = upgrade(text);
                if (next != text) {
                    me.tearsmilk.buyerfy.util.SafeFile.write(file, next);
                    plugin.getLogger().info("stages.yml: the new rewards (limit of gizmos for volume) are in the untouched stages, your own changes are kept");
                }
            } catch (IOException e) {
                plugin.getLogger().warning("stages.yml could not be brought up to date: " + e.getMessage());
            }
        }
        YamlConfiguration y = plugin.read("stages.yml");
        StageRules next = new StageRules(y != null ? y : plugin.bundled("stages.yml"));
        next.problems.forEach(p -> plugin.getLogger().warning(p));
        if (y != null || rules.stages.isEmpty()) {
            rules = next;
        }
    }

    public void close() {
        plugin.market().buffs(null);
        book.close();
    }

    StageRules rules() {
        return rules;
    }

    StageBook book() {
        return book;
    }

    public void open(Player p) {
        menu.open(p);
    }

    // ---------------------------------------------------------------- counting

    /** A paid sale in the usual money, from any part of the buyer; on the thread of the player. */
    public void earned(Player p, String material, String key, double sum) {
        StageRules r = rules;
        if (!r.enabled || sum <= 0) {
            return;
        }
        int done;
        try {
            done = book.earned(p.getUniqueId(), r.stages, material, key, sum);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "stages.log could not be written, this sale does not count for the stages of " + p.getName(), e);
            return;
        }
        if (done >= 0) {
            plugin.messages().send(p, "stages.done", "stage", String.valueOf(done + 1));
        }
    }

    // ---------------------------------------------------------------- rewards

    /** Takes the reward of a finished stage. On the thread of the player. */
    void claim(Player p, int stage) {
        StageRules r = rules;
        boolean ok;
        try {
            ok = stage < r.rewards.size() && book.claim(p.getUniqueId(), stage);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "stages.log could not be written, the reward of " + p.getName() + " waits", e);
            plugin.messages().send(p, "stages.failed");
            return;
        }
        if (!ok) {
            return;
        }
        boolean dropped = false;
        for (StageRules.Reward w : r.rewards.get(stage)) {
            dropped |= give(p, w);
        }
        book.given(p.getUniqueId(), stage);
        plugin.messages().send(p, "stages.claimed", "stage", String.valueOf(stage + 1));
        if (dropped) {
            plugin.messages().send(p, "stages.dropped");
        }
    }

    /** @return whether something did not fit and lies at his feet */
    private boolean give(Player p, StageRules.Reward w) {
        boolean dropped = false;
        if (w.item != null) {
            dropped |= item(p, w.item);
        }
        if (!w.random.isEmpty()) {
            dropped |= item(p, w.random.get(random.nextInt(w.random.size())));
        }
        if (w.money > 0) {
            Economy e = plugin.economy().resolve("");
            if (e == null || !e.deposit(p, w.money)) {
                plugin.getLogger().warning("Stages: " + w.money + " could not be paid to " + p.getName());
            }
        }
        if (w.amethysts > 0) {
            Economy e = plugin.economy().resolve("rubies");
            if (e == null || !e.deposit(p, w.amethysts)) {
                plugin.getLogger().warning("Stages: " + w.amethysts + " amethysts could not be given to " + p.getName() + " (is StartyFy there?)");
            }
        }
        try {
            if (w.level > 0) {
                book.addBuff(p.getUniqueId(), w.level, w.scope, w.stacks * 64);
            }
            if (w.limit != 0 || w.trade != 0 || w.offers != 0 || w.volume != 0) {
                book.addPerks(p.getUniqueId(), w.limit, w.trade, w.offers, w.volume);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "stages.log could not be written: a perk of " + p.getName() + " is lost, give it again", e);
        }
        if (w.command != null && !w.command.trim().isEmpty()) {
            String line = w.command.replace("{player}", p.getName()).replace("{uuid}", p.getUniqueId().toString());
            plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line.startsWith("/") ? line.substring(1) : line));
        }
        return dropped;
    }

    private boolean item(Player p, String line) {
        String[] w = line.trim().split("\\s+");
        Material m = Material.matchMaterial(w[0]);
        int n = w.length > 1 && w[1].matches("\\d{1,4}") ? Integer.parseInt(w[1]) : 1;
        if (m == null || !m.isItem()) {
            plugin.getLogger().warning("Stages: there is no item " + w[0]);
            return false;
        }
        boolean dropped = false;
        while (n > 0) {
            int part = Math.min(n, m.getMaxStackSize());
            n -= part;
            for (ItemStack left : p.getInventory().addItem(new ItemStack(m, part)).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
                dropped = true;
            }
        }
        return dropped;
    }

    // ---------------------------------------------------------------- perks: the API of the other parts

    /** How many stages he has finished. */
    public int finished(UUID player) {
        return book.state(player).done;
    }

    /** Items more that he may sell in trade per rotation. */
    public int limitBonus(UUID player) {
        return book.perks(player).limit;
    }

    /** More gizmos he may spend on volume of trade per round. */
    public int volumeBonus(UUID player) {
        return book.perks(player).volume;
    }

    /** Goods more in his trade assortment. */
    public int tradeSlots(UUID player) {
        return book.perks(player).trade;
    }

    /** Goods more in his special offers. */
    public int offerSlots(UUID player) {
        return book.perks(player).offers;
    }

    /** His best sale multiplier for goods of a category (null = only those for everything count); 1 = none. For display. */
    public double factor(UUID player, String category) {
        StageBook.Buff b = book.best(player, category);
        return b == null ? 1 : 1 + rules.percent(b.level) / 100D;
    }

    /**
     * The average multiplier of the next amount items: every buff of his only for the items it has left, the best ones
     * first, the rest with rank and boosters alone. {@link #consume} uses them up in the same order.
     */
    double split(UUID player, String category, int amount, double base) {
        return split(book.order(player, category), rules, plugin.market().multiplies(), amount, base);
    }

    static double split(List<StageBook.Buff> order, StageRules rules, boolean multiply, int amount, double base) {
        if (amount <= 0) {
            return base;
        }
        double total = 0;
        long rest = amount;
        for (StageBook.Buff b : order) {
            if (rest <= 0) {
                break;
            }
            long n = Math.min(rest, b.items);
            double f = 1 + rules.percent(b.level) / 100D;
            total += n * (multiply ? base * f : Math.max(base, f));
            rest -= n;
        }
        total += rest * base;
        return total / amount;
    }

    /**
     * For every part of the buyer: the average multiplier (rank, boosters and his multipliers) of the next amount items of
     * goods of this category (null = goods without one). Multiply the price of one piece times amount with it. After the
     * sale is paid, call {@link #consume} with the same category and amount.
     */
    public double multiplier(Player p, String category, int amount) {
        return plugin.market().multiplier(p.getUniqueId(), plugin.seller().rank(p), me.tearsmilk.buyerfy.core.Clock.now(), category, amount);
    }

    // ---------------------------------------------------------------- multipliers of several categories

    /** Set by the multiplier part: the categories of a goods key or material (without "", which always counts). */
    public void scopes(java.util.function.Function<String, java.util.Collection<String>> f) {
        scopes = f;
    }

    /** The categories of a good: "" (everything) and those of the multiplier part, else the category given. */
    java.util.List<String> scopesOf(String material, String key, String category) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        out.add("");
        java.util.function.Function<String, java.util.Collection<String>> f = scopes;
        if (f != null) {
            for (String k : new String[] {key, material}) {
                java.util.Collection<String> c = k == null ? null : f.apply(k);
                if (c != null) {
                    c.forEach(x -> out.add(x.toLowerCase(java.util.Locale.ROOT)));
                }
            }
        } else if (category != null && !category.isEmpty()) {
            out.add(category.toLowerCase(java.util.Locale.ROOT));
        }
        return new ArrayList<>(out);
    }

    /**
     * The average multiplier of the next amount pieces of a good: rank and boosters, and per piece the product over all
     * categories of the good of the buff that covers this piece in its category (the best one first, then the next, then 1).
     * After the sale is paid: {@link #consume(UUID, String, String, long)} with the same good and amount.
     */
    public double multiplier(Player p, String material, String key, int amount) {
        double base = plugin.market().boosted(p.getUniqueId(), plugin.seller().rank(p), me.tearsmilk.buyerfy.core.Clock.now());
        List<List<StageBook.Buff>> per = new ArrayList<>();
        for (String scope : scopesOf(material, key, null)) {
            per.add(book.only(p.getUniqueId(), scope));
        }
        return average(per, rules, plugin.market().multiplies(), amount, base);
    }

    /** The average over amount pieces of base combined with the product of the factors of every category at that piece. */
    static double average(List<List<StageBook.Buff>> per, StageRules rules, boolean multiply, int amount, double base) {
        if (amount <= 0) {
            return base;
        }
        int n = per.size();
        int[] at = new int[n];
        long[] used = new long[n];
        long done = 0;
        double total = 0;
        while (done < amount) {
            double product = 1;
            long step = amount - done;
            for (int c = 0; c < n; c++) {
                List<StageBook.Buff> list = per.get(c);
                while (at[c] < list.size() && used[c] >= list.get(at[c]).items) {
                    used[c] -= list.get(at[c]).items;
                    at[c]++;
                }
                if (at[c] < list.size()) {
                    product *= 1 + rules.percent(list.get(at[c]).level) / 100D;
                    step = Math.min(step, list.get(at[c]).items - used[c]);
                }
            }
            double m = multiply ? base * product : Math.max(base, product);
            total += step * m;
            done += step;
            for (int c = 0; c < n; c++) {
                if (at[c] < per.get(c).size()) {
                    used[c] += step;
                }
            }
        }
        return total / amount;
    }

    /** After a paid sale: in every category of the good its buffs use up what they priced, the best first. */
    public void consume(UUID player, String material, String key, long amount) {
        try {
            book.consumeAll(player, scopesOf(material, key, null), amount);
        } catch (IOException e) {
            plugin.getLogger().warning("stages.log: " + e.getMessage());
        }
    }

    /** A multiplier given against a payment (hold 0 = none); source "" = stages, others are kept apart. See {@link #settled}. */
    public void grant(UUID id, int level, String scope, long items, String source, long hold) throws IOException {
        book.grant(id, level, scope == null || scope.equalsIgnoreCase("all") ? "" : scope.toLowerCase(java.util.Locale.ROOT), items, source, hold);
    }

    /** true = the payment arrived, the grant stays; false = it is taken away again. */
    public void settled(long hold, boolean keep) throws IOException {
        book.settled(hold, keep);
    }

    /** Payments with a grant that are not settled, also from before a crash. */
    public List<Long> pending() {
        return book.pending();
    }

    /** Items left on his multipliers of this source. */
    public long left(UUID id, String source) {
        return book.left(id, source);
    }

    /** All his multipliers: level, scope ("" = everything), items left, source. */
    public List<StageBook.Buff> buffs(UUID id) {
        return book.buffs(id);
    }

    /** Percent of a level. */
    public double percent(int level) {
        return rules.percent(level);
    }

    /** After a paid sale that his multiplier made dearer: so many items fewer are left on it. */
    public void consume(UUID player, String category, long items) {
        try {
            book.consume(player, category, items);
        } catch (IOException e) {
            plugin.getLogger().warning("stages.log: " + e.getMessage());
        }
    }

    public boolean move(UUID from, UUID to) {
        try {
            return book.move(from, to);
        } catch (IOException e) {
            plugin.getLogger().warning("stages.log: the stages of " + from + " could not move to " + to + ": " + e.getMessage());
            return false;
        }
    }

    /** %buyerfy_stage% = finished stages; null = not ours. */
    public String placeholder(OfflinePlayer p, String params) {
        if (!params.equalsIgnoreCase("stage")) {
            return null;
        }
        return p == null ? "0" : String.valueOf(book.state(p.getUniqueId()).done);
    }

    // ---------------------------------------------------------------- the command

    /** /buyer stages [reset player] */
    public void command(CommandSender s, String[] a) {
        if (a.length >= 3 && a[1].equalsIgnoreCase("reset")) {
            if (!s.hasPermission("buyerfy.admin")) {
                plugin.messages().send(s, "general.no-permission");
                return;
            }
            @SuppressWarnings("deprecation")
            OfflinePlayer o = Bukkit.getOfflinePlayer(a[2]);
            if (o == null || !o.hasPlayedBefore() && !o.isOnline()) {
                plugin.messages().send(s, "general.no-player");
                return;
            }
            try {
                book.reset(o.getUniqueId());
                plugin.messages().send(s, "stages.reset", "player", a[2]);
            } catch (IOException e) {
                plugin.messages().send(s, "stages.failed");
            }
            return;
        }
        if (!(s instanceof Player)) {
            plugin.messages().send(s, "general.only-players");
        } else if (!s.hasPermission("buyerfy.use")) {
            plugin.messages().send(s, "general.no-permission");
        } else {
            open((Player) s);
        }
    }

    public List<String> complete(CommandSender s, String[] a) {
        if (a.length == 2 && s.hasPermission("buyerfy.admin")) {
            return Collections.singletonList("reset");
        }
        if (a.length == 3 && a[1].equalsIgnoreCase("reset") && s.hasPermission("buyerfy.admin")) {
            List<String> out = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
            return out;
        }
        return Collections.emptyList();
    }
}
