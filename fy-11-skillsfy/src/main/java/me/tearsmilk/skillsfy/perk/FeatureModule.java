package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.booster.Boosters;
import me.tearsmilk.skillsfy.command.AdminCommands;
import me.tearsmilk.skillsfy.command.UserCommands;
import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Claim;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.item.SavedItems;
import me.tearsmilk.skillsfy.item.SkillItems;
import me.tearsmilk.skillsfy.logic.Tree;
import me.tearsmilk.skillsfy.reward.Claims;
import me.tearsmilk.skillsfy.reward.Rewards;
import me.tearsmilk.skillsfy.shop.Shop;
import me.tearsmilk.skillsfy.shop.Work;
import me.tearsmilk.skillsfy.util.Messages;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Puts the parts together: perks, boosters, items, rewards, shop, commands. */
public final class FeatureModule implements Features {

    private final SkillsFyPlugin plugin;
    private final PerkModule perks;
    private final Boosters boosters;
    private final SavedItems saved;
    private final SkillItems items;
    private final Claims claims;
    private final Rewards rewards;
    private final Shop shop;
    private final Work work;

    public FeatureModule(SkillsFyPlugin plugin) {
        this.plugin = plugin;
        perks = new PerkModule(plugin);
        boosters = new Boosters(plugin);
        saved = new SavedItems(plugin);
        items = new SkillItems(plugin, boosters);
        claims = new Claims(plugin, saved, items);
        rewards = new Rewards(plugin, saved, items, claims);
        shop = new Shop(plugin, perks, boosters, saved, items, claims);
        work = new Work(plugin);
    }

    @Override
    public void enable() {
        for (String file : new String[] {"perks.yml", "rewards.yml", "shop.yml"}) {
            plugin.saveMissing(file);
        }
        perks.enable();
        boosters.enable();
        work.enable();
        plugin.engine().listen(rewards);
        for (Listener l : new Listener[] {items, shop, rewards, work}) {
            Bukkit.getPluginManager().registerEvents(l, plugin);
        }
        new UserCommands(plugin, this).register();
        new AdminCommands(plugin, this).register();
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                new me.tearsmilk.skillsfy.hook.PapiExpansion(plugin, this).register();
            } catch (LinkageError | RuntimeException e) {
                plugin.trouble("PlaceholderAPI", e);
            }
        }
    }

    @Override
    public void reload(Problems problems) {
        perks.reload(problems);
        boosters.reload();
        saved.reload(problems);
        rewards.reload(problems);
        shop.reload(problems);
        work.reload();
    }

    @Override
    public void disable() {
        work.disable();
        perks.disable();
    }

    public PerkModule perkModule() {
        return perks;
    }

    public Boosters boosterModule() {
        return boosters;
    }

    public SavedItems savedItems() {
        return saved;
    }

    public SkillItems skillItems() {
        return items;
    }

    public Shop shop() {
        return shop;
    }

    // ---------------------------------------------------------------- perks

    @Override
    public Collection<? extends Features.Perk> perks(String skill) {
        return skill == null ? perks.book().all() : perks.book().of(skill);
    }

    @Override
    public Features.Perk perk(String id) {
        return perks.book().get(id);
    }

    @Override
    public List<Reason> why(Player player, Data data, Features.Perk perk) {
        me.tearsmilk.skillsfy.perk.Perk p = perk == null ? null : perks.book().get(perk.id());
        List<Reason> out = new ArrayList<>();
        Skill skill = p == null ? null : plugin.engine().skill(p.node.skill);
        if (skill == null) {
            out.add(new Reason(Why.ERROR, null, 0, 0));
            return out;
        }
        int have = data.perk(p.id());
        int level = plugin.engine().level(data, p.node.skill);
        Tree.View v = Tree.view(p.node, data.perks, level, Math.max(0, data.points));
        if (v.state == Tree.State.FULL) {
            out.add(new Reason(Why.MAX, null, have, p.node.max));
            return out;
        }
        if (!p.permission.isEmpty() && !player.hasPermission(p.permission)) {
            out.add(new Reason(Why.PERMISSION, null, 0, 0));
        }
        if (v.needLevel > 0) {
            out.add(new Reason(Why.LEVEL, null, level, v.needLevel));
        }
        v.needPerks.forEach((id, need) -> out.add(new Reason(Why.PERK, id, data.perk(id), need)));
        if (v.needPoints > 0) {
            out.add(new Reason(Why.POINTS, null, Math.max(0, data.points), v.cost));
        }
        return out;
    }

    @Override
    public List<Reason> take(Player player, String perkId) {
        List<Reason> out = new ArrayList<>();
        Features.Perk perk = perk(perkId);
        boolean done = perk != null && plugin.data().get(player).edit(d -> {
            out.addAll(why(player, d, perk));
            if (!out.isEmpty()) {
                return false;
            }
            int next = d.perk(perkId) + 1;
            d.points -= perk.cost(next);
            d.perks.put(perkId, next);
            d.spent.merge(perkId, perk.cost(next), Integer::sum);
            return true;
        });
        if (!done && out.isEmpty()) {
            out.add(new Reason(Why.ERROR, null, 0, 0));
        }
        return out;
    }

    @Override
    public double energy(Player player) {
        return perks.energy(player);
    }

    @Override
    public double maxEnergy(Player player) {
        return perks.maxEnergy(player);
    }

    @Override
    public double cooldown(Player player, String perkId) {
        return perks.waiting(player, perkId);
    }

    // ---------------------------------------------------------------- shop

    @Override
    public List<? extends Offer> offers(Player player) {
        return shop.offers(player);
    }

    @Override
    public void buy(Player player, String offerId, Consumer<Boolean> then) {
        shop.buy(player, offerId, then);
    }

    @Override
    public void reset(Player player, String skillId, boolean free, Consumer<Boolean> then) {
        shop.reset(player, skillId, free, then);
    }

    @Override
    public String resetPrice(Player player, String skillId) {
        return shop.resetPrice(player, skillId);
    }

    // ---------------------------------------------------------------- boosters

    @Override
    public List<Booster> boosters(Player player) {
        return Boosters.active(plugin.data().get(player).view());
    }

    @Override
    public List<Booster> globalBoosters() {
        return Boosters.active(plugin.data().server().view());
    }

    @Override
    public void boost(Profile profile, String skill, double multiplier, long seconds, String by) {
        boosters.give(profile, UUID.randomUUID().toString().substring(0, 13), skill, multiplier, seconds, by);
    }

    // ---------------------------------------------------------------- claims and rewards

    @Override
    public ItemStack claimItem(Claim claim) {
        return claims.item(claim);
    }

    @Override
    public int claim(Player player, String id) {
        List<Claim> all = plugin.data().get(player).view().claims;
        if (all.isEmpty()) {
            plugin.messages().send(player, "claim.nothing");
            return 0;
        }
        int got = claims.take(player, id);
        int left = plugin.data().get(player).view().claims.size();
        plugin.messages().send(player, got == 0 ? "claim.no-room" : left > 0 ? "claim.some" : "claim.done", "count", String.valueOf(got), "left", String.valueOf(left));
        return got;
    }

    @Override
    public List<String> nextRewards(Skill skill, int level, int max) {
        return rewards.next(skill, level, max);
    }

    // ---------------------------------------------------------------- admin

    /** @return the name when the data can be changed, else null after telling why not */
    private String target(CommandSender by, Profile target) {
        if (target.isBroken()) {
            plugin.messages().send(by, "admin.broken", "player", plugin.data().name(target.id));
            return null;
        }
        return plugin.data().name(target.id);
    }

    private Skill skill(CommandSender by, String id) {
        Skill s = plugin.engine().skill(id);
        if (s == null) {
            plugin.messages().send(by, "command.no-skill", "skill", String.valueOf(id));
        }
        return s;
    }

    private void told(CommandSender by, Profile target, String name, Skill s) {
        double xp = target.view().xp(s.id);
        plugin.messages().send(by, "admin.xp", "player", name, "skill", Messages.format(null, s.name), "level", String.valueOf(s.level(xp)), "xp", plugin.messages().number(xp));
    }

    @Override
    public void adminXp(CommandSender by, Profile target, String skill, double amount, boolean set) {
        Skill s = skill(by, skill);
        String name = s == null ? null : target(by, target);
        if (name == null) {
            return;
        }
        if (set) {
            plugin.engine().set(target, s, amount);
        } else {
            plugin.engine().give(target, s, amount);
        }
        told(by, target, name, s);
    }

    @Override
    public void adminLevel(CommandSender by, Profile target, String skill, int level) {
        Skill s = skill(by, skill);
        String name = s == null ? null : target(by, target);
        if (name != null) {
            plugin.engine().set(target, s, s.total(level));
            told(by, target, name, s);
        }
    }

    private void change(CommandSender by, Profile target, Predicate<Data> editor) {
        String name = target(by, target);
        if (name != null) {
            target.edit(editor);
            plugin.messages().send(by, "admin.points", "player", name, "points", String.valueOf(target.view().points));
        }
    }

    @Override
    public void adminPoints(CommandSender by, Profile target, int amount, boolean set) {
        change(by, target, d -> {
            d.points = (int) Math.max(0, Math.min(1_000_000, set ? amount : (long) d.points + amount));
            return true;
        });
    }

    @Override
    public void adminPerk(CommandSender by, Profile target, String perkId, int level) {
        me.tearsmilk.skillsfy.perk.Perk p = perks.book().get(perkId);
        String name = p == null ? null : target(by, target);
        if (p == null) {
            plugin.messages().send(by, "command.no-perk", "perk", perkId);
        }
        if (name == null) {
            return;
        }
        int to = Math.max(0, Math.min(p.node.max, level));
        target.edit(d -> {
            int paid = d.spent.getOrDefault(perkId, 0);
            int keep = to == 0 ? 0 : Math.min(paid, p.node.spent(to)); // given levels are free, for those taken away the points come back
            d.points += paid - keep;
            if (to == 0) {
                d.perks.remove(perkId);
                d.spent.remove(perkId);
            } else {
                d.perks.put(perkId, to);
                d.spent.put(perkId, keep);
            }
            return true;
        });
        plugin.messages().send(by, "admin.perk", "player", name, "perk", Messages.format(null, p.name), "level", String.valueOf(to), "points", String.valueOf(target.view().points));
    }

    @Override
    public void adminReset(CommandSender by, Profile target, String skillId) {
        change(by, target, d -> {
            perks.reset(d, skillId);
            return true;
        });
    }

    /** All ids, for the completion of commands. */
    public List<String> skillIds() {
        List<String> out = new ArrayList<>();
        plugin.engine().skills().forEach(s -> out.add(s.id));
        return out;
    }
}
