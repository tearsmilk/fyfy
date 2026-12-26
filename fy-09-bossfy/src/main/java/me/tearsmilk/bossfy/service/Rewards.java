package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.economy.Economy;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightResult;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Problems;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.TranslatableComponent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Shares what a boss leaves among those who hurt it. */
public final class Rewards {

    private final BossFyPlugin plugin;
    private final Claims claims;
    private final Cores cores;
    private final Shop shop;
    private final SavedItems saved;
    private final Random random = new Random();
    private volatile Map<String, Loot> loot = Collections.emptyMap();

    Rewards(BossFyPlugin plugin, Claims claims, Cores cores, Shop shop, SavedItems saved) {
        this.plugin = plugin;
        this.claims = claims;
        this.cores = cores;
        this.shop = shop;
        this.saved = saved;
    }

    void reload(Problems problems) {
        plugin.saveMissing("rewards.yml");
        plugin.upgrade("rewards.yml");
        YamlConfiguration yaml = plugin.read("rewards.yml");
        ConfigurationSection themes = yaml.getConfigurationSection("themes");
        Map<String, Loot> read = new HashMap<>();
        Problems quiet = new Problems(problems.language); // the shared blocks are read once per boss but reported once
        boolean first = true;
        for (BossType b : plugin.bosses().all()) {
            Problems shared = first ? problems : quiet;
            first = false;
            List<Params> sources = new ArrayList<>();
            if (b.loot != null) {
                sources.add(new Params(b.loot, "bosses.yml, " + b.id + ", loot", problems));
            }
            ConfigurationSection theme = themes == null ? null : themes.getConfigurationSection(b.theme);
            if (theme != null) {
                sources.add(new Params(theme, "rewards.yml, " + b.theme, shared));
            }
            sources.add(new Params(yaml.getConfigurationSection("default"), "rewards.yml, default", shared));
            read.put(b.id, new Loot(saved::get, sources.toArray(new Params[0])));
        }
        if (themes != null) {
            for (String t : themes.getKeys(false)) {
                if (!plugin.bosses().themes().containsKey(t)) {
                    problems.add("rewards.yml", "there is no theme '" + t + "'");
                }
            }
        }
        loot = read;
    }

    public Loot of(BossType b) {
        return loot.get(b.id);
    }

    public double minimum() {
        return plugin.getConfig().getDouble("rewards.min-percent") / 100;
    }

    /** Those who take part, the best first. */
    List<DamageLedger.Share> worthy(FightResult r) {
        List<DamageLedger.Share> out = new ArrayList<>();
        for (DamageLedger.Share s : r.ranking) {
            if (s.part >= minimum() - 1e-9 && s.damage > 0) {
                out.add(s);
            }
        }
        return out;
    }

    /** On the thread of the arena, exactly once per fight; while the server stops only the writing is done. */
    void ended(Fight fight, FightResult r) {
        boolean killed = r.outcome == FightResult.Outcome.KILLED;
        List<DamageLedger.Share> who = worthy(r);
        Loot l = loot.get(r.boss.id);
        Map<UUID, List<Claim>> mine = new LinkedHashMap<>();
        if (killed && l != null) {
            Map<UUID, List<Loot.Prize>> rolled = l.roll(who, r.lastHit, random);
            Cores.Core core = fight.request instanceof Cores.Summon ? ((Cores.Summon) fight.request).core : null;
            double part = core == null ? 1 : part(rolled.values(), core);
            rolled.forEach((id, prizes) -> {
                String name = r.ranking.stream().filter(s -> s.id.equals(id)).findFirst().map(s -> s.name).orElse("");
                mine.put(id, claims(r, id, name, prizes, core, part));
            });
        }
        List<Claim> all = new ArrayList<>();
        mine.values().forEach(all::addAll);
        claims.add(all, () -> {
            if (plugin.isEnabled()) {
                mine.forEach(this::hand);
            }
        });
        if (plugin.isEnabled() && r.outcome != FightResult.Outcome.STOPPED && !r.ranking.isEmpty()) {
            summary(r, who, killed);
        }
    }

    /**
     * A called boss never pays more than a part of what its core costs, otherwise friends and second accounts,
     * for whom the pool grows, could buy cores to print money.
     */
    private double part(Collection<List<Loot.Prize>> all, Cores.Core core) {
        double sum = 0;
        for (List<Loot.Prize> mine : all) {
            for (Loot.Prize p : mine) {
                sum += money(p) && same(p.currency, core.currency) ? p.amount : 0;
            }
        }
        return part(sum, core.price, plugin.getConfig().getDouble("cores.max-money-percent"));
    }

    static double part(double sum, double price, double percent) {
        double most = price * percent / 100;
        return percent <= 0 || sum <= most ? 1 : most / sum;
    }

    private static boolean money(Loot.Prize p) {
        return p.entry == null || p.entry.money != null;
    }

    private boolean same(String a, String b) {
        return a.equalsIgnoreCase(b) || shop.economy(a) != null && shop.economy(a) == shop.economy(b);
    }

    private List<Claim> claims(FightResult r, UUID id, String name, List<Loot.Prize> prizes, Cores.Core core, double part) {
        List<Claim> out = new ArrayList<>();
        Map<String, Double> money = new LinkedHashMap<>(); // several sums are paid as one
        int n = 0;
        for (Loot.Prize p : prizes) {
            String key = r.fightId.replace("-", "").substring(0, 16) + "." + id.toString().substring(0, 8) + "." + n++;
            if (money(p)) {
                money.merge(p.currency, core != null && same(p.currency, core.currency) ? p.amount * part : p.amount, Double::sum);
            } else if (p.entry.command != null) {
                for (int i = 0; i < (int) p.amount; i++) {
                    String c = p.entry.command.startsWith("/") ? p.entry.command.substring(1) : p.entry.command;
                    out.add(new Claim(key + "." + i, id, Claim.Kind.COMMAND, c.replace("{player}", name).replace("{uuid}", id.toString())
                            .replace("{boss}", r.boss.id).replace("{arena}", r.arena), "", r.boss.name, r.endedAt, p.entry.label));
                }
            } else {
                ItemStack item = item(p.entry, r.boss);
                if (item == null) {
                    plugin.getLogger().warning("A reward of " + r.boss.id + " does not exist now and was left out: "
                            + (p.entry.item != null ? p.entry.item : "core " + p.entry.core));
                    continue;
                }
                int left = (int) p.amount * (p.entry.item != null && item.getAmount() > 1 ? item.getAmount() : 1);
                for (int i = 0; left > 0; i++) {
                    ItemStack stack = item.clone();
                    stack.setAmount(Math.min(left, Math.max(1, item.getMaxStackSize())));
                    left -= stack.getAmount();
                    out.add(Claim.item(key + "." + i, id, stack, r.boss.name));
                }
            }
            if (p.entry != null && p.entry.broadcast && plugin.isEnabled()) {
                Bukkit.getOnlinePlayers().forEach(x -> send(x, "rewards.broadcast", label(p, r.boss), "player", name, "boss", r.boss.name));
            }
        }
        int m = 0;
        for (Map.Entry<String, Double> e : money.entrySet()) {
            Economy eco = shop.economy(e.getKey());
            double v = eco != null && eco.whole() ? Math.floor(e.getValue()) : Math.floor(e.getValue() * 100 + 1e-6) / 100;
            if (v > 0) {
                out.add(new Claim(r.fightId.replace("-", "").substring(0, 16) + "." + id.toString().substring(0, 8) + ".m" + m++, id, Claim.Kind.MONEY,
                        String.valueOf(v), eco != null ? eco.id() : e.getKey(), r.boss.name, r.endedAt, ""));
            }
        }
        return out;
    }

    /** Null when the server does not know it. */
    public ItemStack item(Loot.Entry e, BossType boss) {
        if (e.core != null) {
            Cores.Core c = cores.get(e.core.equalsIgnoreCase("own") ? boss.id : e.core.equalsIgnoreCase("theme") ? "theme:" + boss.theme : e.core);
            return c == null ? null : cores.item(c, 1);
        }
        return e.item == null ? null : e.item(saved::get);
    }

    /** Give at once to those who are here and alive; the rest waits in the storage. */
    private void hand(UUID id, List<Claim> mine) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || mine.isEmpty()) {
            return;
        }
        plugin.sched().entity(p, () -> {
            boolean direct = plugin.getConfig().getBoolean("rewards.direct");
            List<BaseComponent> got = new ArrayList<>();
            for (Claim c : mine) {
                if (!got.isEmpty()) {
                    got.addAll(java.util.Arrays.asList(TextComponent.fromLegacyText(plugin.messages().get("rewards.comma"))));
                }
                got.add(label(c));
            }
            TextComponent list = new TextComponent();
            got.forEach(list::addExtra);
            send(p, "rewards.yours", list);
            if (!direct || p.isDead() || claims.collect(p, mine) > 0) {
                stored(p);
            }
        });
    }

    /** "N things are waiting", a click opens them. */
    void stored(Player p) {
        String text = plugin.messages().raw("rewards.stored", "");
        if (!text.isEmpty()) {
            BaseComponent[] parts = TextComponent.fromLegacyText(plugin.messages().line(p, "prefix")
                    + plugin.messages().line(p, "rewards.stored", "count", String.valueOf(claims.count(p.getUniqueId()))));
            for (BaseComponent c : parts) {
                c.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/boss rewards"));
            }
            p.spigot().sendMessage(parts);
        }
    }

    // ---------------------------------------------------------------- names of things

    /** The name a player sees: a custom one, or that of the game in his own language. */
    public static BaseComponent label(ItemStack item) {
        BaseComponent name;
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            name = new TextComponent(TextComponent.fromLegacyText(item.getItemMeta().getDisplayName()));
        } else {
            String key = item.getType().getKey().getKey();
            name = new TranslatableComponent((item.getType().isBlock() ? "block" : "item") + ".minecraft." + key);
            name.setColor(net.md_5.bungee.api.ChatColor.WHITE);
        }
        if (item.getAmount() > 1) {
            TextComponent n = new TextComponent(" x" + item.getAmount());
            n.setColor(net.md_5.bungee.api.ChatColor.GRAY);
            TextComponent both = new TextComponent();
            both.addExtra(name);
            both.addExtra(n);
            return both;
        }
        return name;
    }

    public BaseComponent label(Claim c) {
        if (c.kind == Claim.Kind.MONEY) {
            return new TextComponent(TextComponent.fromLegacyText(plugin.messages().get("rewards.money", "money", shop.money(shop.economy(c.currency), c.amount()))));
        }
        ItemStack item = c.kind == Claim.Kind.ITEM ? c.item() : null;
        return item != null ? label(item) : new TextComponent(TextComponent.fromLegacyText(Messages.format(null,
                c.label.isEmpty() ? plugin.messages().raw("rewards.special", "") : c.label)));
    }

    private BaseComponent label(Loot.Prize p, BossType boss) {
        if (!p.entry.label.isEmpty()) {
            return new TextComponent(TextComponent.fromLegacyText(Messages.format(null, p.entry.label)));
        }
        ItemStack item = p.entry.item != null || p.entry.core != null ? item(p.entry, boss) : null;
        return item != null ? label(item) : new TextComponent(TextComponent.fromLegacyText(p.entry.money != null
                ? plugin.messages().get("rewards.money", "money", shop.money(shop.economy(p.currency), p.amount)) : plugin.messages().get("rewards.special")));
    }

    /** A line with one part that is more than text, in the place of {what}. */
    private void send(Player p, String path, BaseComponent what, String... values) {
        String text = plugin.messages().raw(path, "");
        if (text.isEmpty()) {
            return;
        }
        int at = text.indexOf("{what}");
        TextComponent line = new TextComponent();
        for (BaseComponent c : TextComponent.fromLegacyText(plugin.messages().line(p, "prefix")
                + Messages.format(p, at < 0 ? text : text.substring(0, at), values))) {
            line.addExtra(c);
        }
        if (at >= 0) {
            line.addExtra(what);
            for (BaseComponent c : TextComponent.fromLegacyText(Messages.format(p, text.substring(at + 6), values))) {
                line.addExtra(c);
            }
        }
        p.spigot().sendMessage(line);
    }

    // ---------------------------------------------------------------- the chat after a fight

    private void summary(FightResult r, List<DamageLedger.Share> who, boolean killed) {
        Messages m = plugin.messages();
        int lines = plugin.getConfig().getInt("rewards.summary-lines");
        boolean everybody = plugin.getConfig().getBoolean("rewards.summary-for-everybody");
        String last = r.lastHit == null ? "" : r.ranking.stream().filter(s -> s.id.equals(r.lastHit)).findFirst().map(s -> s.name).orElse("");
        List<String> out = new ArrayList<>();
        String[] head = {"boss", r.boss.name, "arena", r.arena, "time", m.time(r.seconds), "players", String.valueOf(r.ranking.size()), "player", last};
        out.add(Messages.shared(m.raw(killed ? "summary.killed" : "summary.left", ""), head));
        for (DamageLedger.Share s : r.ranking) {
            if (s.place <= lines) {
                String key = "summary.place-" + s.place;
                out.add(Messages.shared(m.raw(key, m.raw("summary.place", "")), "place", String.valueOf(s.place), "player", s.name,
                        "percent", m.percent(s.part), "damage", m.number(s.damage)));
            }
        }
        if (!last.isEmpty()) {
            out.add(Messages.shared(m.raw("summary.last-hit", ""), head));
        }
        out.removeIf(String::isEmpty);
        Map<UUID, DamageLedger.Share> byId = new HashMap<>();
        r.ranking.forEach(s -> byId.put(s.id, s));
        for (Player p : Bukkit.getOnlinePlayers()) {
            DamageLedger.Share s = byId.get(p.getUniqueId());
            if (s == null && !everybody) {
                continue;
            }
            out.forEach(p::sendMessage);
            if (s != null) {
                m.send(p, killed && !who.contains(s) ? "summary.too-little" : "summary.own", "place", String.valueOf(s.place),
                        "percent", m.percent(s.part), "damage", m.number(s.damage), "min", m.number(minimum() * 100));
            }
        }
        out.forEach(Bukkit.getConsoleSender()::sendMessage);
    }

}
