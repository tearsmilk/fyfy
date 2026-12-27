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

    private Stages(BuyerFyPlugin plugin, StageBook book) {
        this.plugin = plugin;
        this.book = book;
        this.menu = new StageMenu(plugin, this);
    }

    public static Stages start(BuyerFyPlugin plugin) {
        try {
            Stages s = new Stages(plugin, new StageBook(new File(plugin.getDataFolder(), "stages.log"), t -> plugin.getLogger().warning(t)));
            s.reload();
            plugin.market().buffs(s::factor);
            return s;
        } catch (IOException e) {
            throw new IllegalStateException("stages.log cannot be read: " + e.getMessage(), e);
        }
    }

    public void reload() {
        if (!new File(plugin.getDataFolder(), "stages.yml").exists()) {
            plugin.saveResource("stages.yml", false);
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
            if (w.limit != 0 || w.trade != 0 || w.offers != 0) {
                book.addPerks(p.getUniqueId(), w.limit, w.trade, w.offers);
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

    /** Items more that he may sell in trade per rotation. */
    public int limitBonus(UUID player) {
        return book.perks(player).limit;
    }

    /** Goods more in his trade assortment. */
    public int tradeSlots(UUID player) {
        return book.perks(player).trade;
    }

    /** Goods more in his special offers. */
    public int offerSlots(UUID player) {
        return book.perks(player).offers;
    }

    /** His sale multiplier for goods of a category (null = only those for everything count); 1 = none. */
    public double factor(UUID player, String category) {
        StageBook.Buff b = book.best(player, category);
        return b == null ? 1 : 1 + rules.percent(b.level) / 100D;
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
