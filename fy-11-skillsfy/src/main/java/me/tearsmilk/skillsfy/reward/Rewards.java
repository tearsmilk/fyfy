package me.tearsmilk.skillsfy.reward;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.LevelListener;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.economy.Economy;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.item.SavedItems;
import me.tearsmilk.skillsfy.item.SkillItems;
import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Price;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Steps;
import me.tearsmilk.skillsfy.shop.Money;
import me.tearsmilk.skillsfy.util.Messages;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Rewards for levels, rewards.yml. Each level of a skill is rewarded once for ever: the level is marked in the data first, in the same
 * step the items come into the claims, and only when that is on the disk money and commands follow.
 */
public final class Rewards implements LevelListener, Listener {

    private static final List<String> KEYS = Arrays.asList("skill", "every", "from", "levels", "money", "points", "items", "commands", "message");

    private static final class Reward {
        Match skill;
        Steps steps;
        /** Of the number of the level: "10+5" gives more every time. */
        Scale money;
        String currency;
        int points;
        List<String> items;
        List<String> commands;
        String message;
    }

    /** What has to be done after saving. */
    private static final class Gift {
        final Reward reward;
        final int level;

        Gift(Reward reward, int level) {
            this.reward = reward;
            this.level = level;
        }
    }

    private final SkillsFyPlugin plugin;
    private final SavedItems saved;
    private final SkillItems own;
    private final Claims claims;
    private volatile List<Reward> rewards = Collections.emptyList();

    public Rewards(SkillsFyPlugin plugin, SavedItems saved, SkillItems own, Claims claims) {
        this.plugin = plugin;
        this.saved = saved;
        this.own = own;
        this.claims = claims;
    }

    public void reload(Problems problems) {
        List<Reward> next = new ArrayList<>();
        ConfigurationSection all = plugin.read("rewards.yml").getConfigurationSection("rewards");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            try {
                ConfigurationSection y = all.getConfigurationSection(id);
                if (y == null) {
                    throw new IllegalArgumentException("is not a section");
                }
                for (String key : y.getKeys(false)) {
                    if (!KEYS.contains(key)) {
                        problems.add("rewards.yml: " + id, key + " is not known, possible: " + String.join(", ", KEYS));
                    }
                }
                Reward r = new Reward();
                r.skill = y.contains("skill") ? Match.parse(y.get("skill"), Collections.emptyMap()) : Match.ANY;
                r.steps = new Steps(y.getInt("every"), y.getInt("from"), y.isInt("levels") ? Collections.singleton(y.getInt("levels")) : y.getIntegerList("levels"));
                String[] money = y.getString("money", "0").trim().split("\\s+");
                r.money = Scale.parse(money[0]);
                r.currency = Price.parse("0" + (money.length > 1 ? " " + money[1] : "")).currency;
                r.points = Math.max(0, y.getInt("points"));
                r.items = y.getStringList("items");
                r.commands = y.getStringList("commands");
                r.message = y.getString("message", "");
                for (String line : r.items) {
                    saved.check(line, own);
                }
                next.add(r);
            } catch (IllegalArgumentException e) {
                problems.add("rewards.yml: " + id, e.getMessage());
            }
        }
        rewards = next;
    }

    /** What the next levels bring, for the menus: ready lines, "&7Level 10: ...". Empty = nothing. */
    public List<String> next(Skill skill, int level, int max) {
        List<String> out = new ArrayList<>();
        for (int n = level + 1; n <= skill.maxLevel && out.size() < max; n++) {
            List<String> parts = new ArrayList<>();
            if (skill.points(n - 1, n) > 0) {
                parts.add(plugin.messages().get("reward.points", "count", String.valueOf(skill.points(n - 1, n))));
            }
            for (Reward r : rewards) {
                if (fits(r, skill, n)) {
                    if (money(r, n) > 0) {
                        parts.add(Money.text(plugin, plugin.economy().resolve(r.currency), money(r, n)));
                    }
                    if (r.points > 0) {
                        parts.add(plugin.messages().get("reward.points", "count", String.valueOf(r.points)));
                    }
                    if (!r.items.isEmpty()) {
                        parts.add(plugin.messages().get("reward.items", "count", String.valueOf(r.items.size())));
                    }
                    if (!r.message.isEmpty()) {
                        parts.add(Messages.format(null, r.message, "level", String.valueOf(n)));
                    }
                }
            }
            if (!parts.isEmpty()) {
                out.add(plugin.messages().get("reward.next", "level", String.valueOf(n), "what", String.join(plugin.messages().get("reward.and"), parts)));
            }
        }
        return out;
    }

    private static boolean fits(Reward r, Skill skill, int level) {
        return r.steps.at(level) && r.skill.test(skill.id.toUpperCase(Locale.ROOT));
    }

    private static double money(Reward r, int level) {
        return Math.max(0, Math.round(r.money.at(level, 0) * 100) / 100D);
    }

    @Override
    public void onLevel(Player player, Skill skill, int from, int to) {
        check(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        check(e.getPlayer());
    }

    /** Gives everything for the levels that were not rewarded yet. On the thread of the player. */
    public void check(Player player) {
        Profile profile = plugin.data().get(player);
        Map<Skill, List<Gift>> gifts = new LinkedHashMap<>();
        boolean changed = profile.edit(d -> {
            gifts.clear();
            for (Skill s : plugin.engine().skills()) {
                int done = d.rewarded.getOrDefault(s.id, 0);
                int level = plugin.engine().level(d, s.id);
                if (level <= done) {
                    continue;
                }
                List<Gift> his = new ArrayList<>();
                for (int n = done + 1; n <= level; n++) {
                    for (Reward r : rewards) {
                        if (fits(r, s, n)) {
                            his.add(new Gift(r, n));
                            d.points += r.points;
                            for (String line : r.items) {
                                claims.add(d, line, "level:" + s.id + ":" + n);
                            }
                        }
                    }
                }
                d.rewarded.put(s.id, level);
                gifts.put(s, his);
            }
            return !gifts.isEmpty();
        });
        if (!changed) {
            return;
        }
        plugin.data().saved(profile, player, () -> {
            int items = 0;
            for (Map.Entry<Skill, List<Gift>> e : gifts.entrySet()) {
                for (Gift g : e.getValue()) {
                    items += g.reward.items.size();
                    give(player, e.getKey(), g);
                }
            }
            if (items > 0 && player.isOnline() && !player.isDead()) {
                claims.take(player, null);
                int left = profile.view().claims.size();
                if (left > 0) {
                    plugin.messages().send(player, "claim.waiting", "count", String.valueOf(left));
                }
            }
        });
    }

    private void give(Player player, Skill skill, Gift g) {
        String[] v = {"player", player.getName(), "uuid", player.getUniqueId().toString(), "skill", skill.id, "skill_name", Messages.format(null, skill.name),
                "level", String.valueOf(g.level)};
        double sum = money(g.reward, g.level);
        if (sum > 0) {
            Economy e = plugin.economy().resolve(g.reward.currency);
            if (e != null && e.whole()) {
                sum = Math.floor(sum);
            }
            if (e == null || !e.deposit(player, sum)) {
                plugin.getLogger().warning("The reward of " + sum + " for level " + g.level + " of " + skill.id + " could not be paid to " + player.getName()
                        + (e == null ? ": there is no such economy" : " (" + e.id() + ")"));
            } else {
                plugin.messages().send(player, "reward.money", "money", Money.text(plugin, e, sum), "skill", v[7], "level", v[9]);
            }
        }
        if (!g.reward.message.isEmpty()) {
            player.sendMessage(Messages.format(player, g.reward.message, v));
        }
        run(plugin, player, g.reward.commands, v);
    }

    /** From the console, on the thread for it. */
    public static void run(SkillsFyPlugin plugin, Player player, List<String> commands, String... values) {
        for (String line : commands) {
            String text = line;
            for (int i = 0; i + 1 < values.length; i += 2) {
                text = text.replace("{" + values[i] + "}", values[i + 1]);
            }
            String ready = me.tearsmilk.skillsfy.hook.Hooks.placeholders(player, text.startsWith("/") ? text.substring(1) : text);
            plugin.sched().global(() -> {
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), ready);
                } catch (RuntimeException e) {
                    plugin.trouble("Command \"" + ready + "\"", e);
                }
            });
        }
    }
}
