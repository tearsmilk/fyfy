package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Daily;
import me.tearsmilk.buyerfy.core.Deal;
import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.logging.Level;

/** The daily deal of the main menu: what counts, the reward, and how it looks. */
public final class DailyDeal {

    private final BuyerFyPlugin plugin;
    private final Daily daily;
    private final Random random = new Random();

    public DailyDeal(BuyerFyPlugin plugin, Daily daily) {
        this.plugin = plugin;
        this.daily = daily;
    }

    public Daily daily() {
        return daily;
    }

    /** daily: of config.yml. @param problems gets what makes no sense */
    public static Daily.Rules rules(ConfigurationSection y, ZoneId zone, List<String> problems) {
        Daily.Rules r = new Daily.Rules();
        r.zone = zone;
        if (y == null) {
            r.enabled = false;
            return r;
        }
        r.enabled = y.getBoolean("enabled", true);
        r.resetHour = Math.max(0, Math.min(23, y.getInt("reset-hour", 0)));
        r.max = Math.max(1, Math.min(100, y.getInt("streak.max", 14)));
        r.minus = "minus".equalsIgnoreCase(y.getString("streak.missed", "reset"));
        ConfigurationSection tasks = y.getConfigurationSection("tasks");
        for (String id : tasks == null ? java.util.Collections.<String>emptySet() : tasks.getKeys(false)) {
            double sum = tasks.getDouble(id + ".sum", 0);
            List<String> items = tasks.getStringList(id + ".items");
            if (sum <= 0 || items.isEmpty()) {
                problems.add("config.yml, daily.tasks." + id + ": needs sum above 0 and items");
                continue;
            }
            r.tasks.add(new Daily.Task(id, tasks.getString(id + ".text", id), sum, items));
        }
        for (Map<?, ?> m : y.getMapList("rewards")) {
            Object w = m.get("weight");
            Daily.Reward reward = new Daily.Reward(w instanceof Number ? ((Number) w).intValue() : 1, String.valueOf(m.get("text") == null ? "" : m.get("text")),
                    m.get("money") instanceof Number ? ((Number) m.get("money")).doubleValue() : 0, m.get("amethysts") instanceof Number ? ((Number) m.get("amethysts")).longValue() : 0,
                    m.get("item") == null ? null : String.valueOf(m.get("item")), m.get("command") == null ? null : String.valueOf(m.get("command")));
            if (m.get("multiplier") instanceof Map) {
                Map<?, ?> x = (Map<?, ?>) m.get("multiplier");
                reward.level = x.get("level") instanceof Number ? ((Number) x.get("level")).intValue() : 0;
                reward.stacks = x.get("stacks") instanceof Number ? ((Number) x.get("stacks")).longValue() : 0;
                Object scope = x.get("scope");
                reward.scope = scope == null || String.valueOf(scope).equalsIgnoreCase("all") ? "" : String.valueOf(scope).toLowerCase(java.util.Locale.ROOT);
            }
            r.rewards.add(reward);
        }
        if (r.enabled && r.tasks.isEmpty()) {
            problems.add("config.yml, daily.tasks: there is no task, the daily deal is off");
        }
        return r;
    }

    public static ZoneId zone(String name) {
        try {
            return name == null || name.trim().isEmpty() ? ZoneId.systemDefault() : ZoneId.of(name.trim());
        } catch (DateTimeException e) {
            return ZoneId.systemDefault();
        }
    }

    /** After a sale was paid, on the thread of the player. Only goods of the usual money count. Feeds the trade stages too. */
    void sold(Player p, Deal deal, String currency) {
        if (currency != null && !currency.isEmpty()) {
            return;
        }
        Daily.Task t = daily.task(daily.day(Clock.now()));
        double sum = 0;
        for (Deal.Part part : deal.parts) {
            if (!part.goods.currency.isEmpty()) {
                continue;
            }
            if (t != null && t.counts(part.goods.item, part.goods.key)) {
                sum += part.sum;
            }
            if (plugin.stages() != null) {
                plugin.stages().earned(p, part.goods.item, part.goods.key, part.sum);
                if (!part.season) { // seasonal goods have one price for all, no multiplier made them dearer
                    plugin.stages().consume(p.getUniqueId(), part.goods.item, part.goods.key, part.amount);
                }
            }
        }
        add(p, sum);
    }

    /**
     * For other parts of the buyer (special offers, black market): one sale that is paid already. Call it only after the
     * money has arrived, on the thread of the player. It counts for the daily deal when it was paid in the usual money and
     * the item is one of today's task, and for the trade stages; finishing a day hands out its reward and tells him at once.
     *
     * @param material the material of what was sold, like "COAL"
     * @param key      its name in the files of that part, or null; a task may name it too
     * @param sum      the money he got for it, with all multipliers
     * @param currency "" or null = the usual money; any other does not count
     */
    public void sold(Player p, String material, String key, double sum, String currency) {
        sold(p, material, key, sum, currency, 0);
    }

    /** The same; amount = items sold, so many are used up from his sale multiplier for everything (trade stages). */
    public void sold(Player p, String material, String key, double sum, String currency, int amount) {
        if (currency != null && !currency.isEmpty()) {
            return;
        }
        if (plugin.stages() != null) {
            plugin.stages().earned(p, material, key, sum);
            if (amount > 0) {
                plugin.stages().consume(p.getUniqueId(), material, key, amount);
            }
        }
        Daily.Task t = daily.task(daily.day(Clock.now()));
        if (t != null && material != null && t.counts(material, key == null ? material : key)) {
            add(p, sum);
        }
    }

    /** The same as {@link #sold(Player, String, String, double, String)} in the usual money. */
    public void recordSale(Player p, String material, String key, double paid) {
        sold(p, material, key, paid, "");
    }

    private void add(Player p, double sum) {
        if (sum <= 0) {
            return;
        }
        long now = Clock.now();
        Daily.Done done;
        try {
            done = daily.earned(p.getUniqueId(), sum, now, random);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "daily.log could not be written, this sale does not count for the daily deal of " + p.getName(), e);
            return;
        }
        if (done != null) {
            reward(p, done, daily.day(now));
        }
    }

    private void reward(Player p, Daily.Done done, String day) {
        List<Daily.Reward> all = daily.rules().rewards;
        Daily.Reward r = done.reward >= 0 && done.reward < all.size() ? all.get(done.reward) : null;
        plugin.messages().send(p, "daily.done", "reward", r == null ? "-" : r.text, "streak", String.valueOf(done.streak), "max", String.valueOf(daily.rules().max));
        if (r != null) {
            give(p, r);
        }
        daily.paid(p.getUniqueId(), day);
    }

    private void give(Player p, Daily.Reward r) {
        if (r.money > 0) {
            Economy e = plugin.economy().resolve("");
            if (e == null || !e.deposit(p, r.money)) {
                plugin.getLogger().warning("Daily deal: " + r.money + " could not be paid to " + p.getName());
            }
        }
        if (r.amethysts > 0) {
            Economy e = plugin.economy().resolve("rubies");
            if (e == null || !e.deposit(p, r.amethysts)) {
                plugin.getLogger().warning("Daily deal: " + r.amethysts + " amethysts could not be given to " + p.getName() + " (is StartyFy there?)");
            }
        }
        if (r.item != null && !r.item.trim().isEmpty()) {
            String[] w = r.item.trim().split("\\s+");
            Material m = Material.matchMaterial(w[0]);
            int n = w.length > 1 && w[1].matches("\\d{1,4}") ? Integer.parseInt(w[1]) : 1;
            if (m == null || !m.isItem()) {
                plugin.getLogger().warning("Daily deal: there is no item " + w[0]);
            } else {
                while (n > 0) {
                    int part = Math.min(n, m.getMaxStackSize());
                    n -= part;
                    for (ItemStack left : p.getInventory().addItem(new ItemStack(m, part)).values()) {
                        p.getWorld().dropItem(p.getLocation(), left);
                    }
                }
            }
        }
        if (r.level > 0 && r.stacks > 0 && plugin.stages() != null) {
            try {
                plugin.stages().grant(p.getUniqueId(), r.level, r.scope, r.stacks * 64, "", 0);
            } catch (IOException e) {
                plugin.getLogger().warning("Daily deal: the multiplier of " + p.getName() + " could not be written down: " + e.getMessage());
            }
        }
        if (r.command != null && !r.command.trim().isEmpty()) {
            String line = r.command.replace("{player}", p.getName()).replace("{uuid}", p.getUniqueId().toString());
            plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line.startsWith("/") ? line.substring(1) : line));
        }
    }

    // ---------------------------------------------------------------- the look

    /** Words for the icon of the main menu. */
    public String[] values(Player p) {
        long now = Clock.now();
        String day = daily.day(now);
        Daily.Task t = daily.task(day);
        Daily.State s = daily.state(p.getUniqueId(), day);
        int streak = daily.streak(p.getUniqueId(), day);
        int max = daily.rules().max;
        Economy e = plugin.economy().resolve("");
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < max; i++) {
            bar.append(i < streak ? plugin.messages().raw("daily.bar-on", "{#title}■") : plugin.messages().raw("daily.bar-off", "{#dark}■"));
        }
        StringBuilder rewards = new StringBuilder();
        for (Daily.Reward r : daily.rules().rewards) {
            rewards.append(rewards.length() == 0 ? "" : "\n").append(plugin.messages().raw("daily.reward-line", "{#soft}- &f{reward}").replace("{reward}", r.text));
        }
        boolean done = daily.done(p.getUniqueId(), day);
        return new String[] {"task", t == null ? "-" : t.text, "sum", t == null ? "0" : plugin.money(e, t.sum), "need", t == null ? "0" : BuyerFyPlugin.number(t.sum),
                "progress", BuyerFyPlugin.number(Math.floor(s.progress)), "bar", bar.toString(), "percent", String.valueOf(streak * 100 / Math.max(1, max)),
                "streak", String.valueOf(streak), "max", String.valueOf(max), "rewards", rewards.toString(),
                "state", done ? plugin.messages().raw("daily.state-done", "").replace("{time}", plugin.time(daily.left(now))) : plugin.messages().raw("daily.state-open", "")};
    }

    public boolean on() {
        return daily.rules().enabled && !daily.rules().tasks.isEmpty();
    }
}
