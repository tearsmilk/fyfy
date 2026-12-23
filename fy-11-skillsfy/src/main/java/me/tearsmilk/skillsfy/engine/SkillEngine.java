package me.tearsmilk.skillsfy.engine;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.api.SkillLevelUpEvent;
import me.tearsmilk.skillsfy.api.XpGainEvent;
import me.tearsmilk.skillsfy.core.LevelListener;
import me.tearsmilk.skillsfy.core.Multiplier;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Skills, XP and levels. */
public final class SkillEngine {

    /** Whether skills work where he is, asked at most once a second. */
    private static final class Here {
        long time;
        boolean allowed;
        UUID world;
    }

    private final SkillsFyPlugin plugin;
    private volatile Map<String, Skill> skills = Collections.emptyMap();
    private final List<LevelListener> listeners = new CopyOnWriteArrayList<>();
    private final List<Multiplier> multipliers = new CopyOnWriteArrayList<>();
    private final Placed placed;
    private final Regions regions;
    final AntiFarm antiFarm = new AntiFarm();
    private final Sources sources;
    private final ConcurrentHashMap<UUID, Here> here = new ConcurrentHashMap<>();
    private final ThreadLocal<Integer> extra = ThreadLocal.withInitial(() -> 0);

    private volatile Set<String> worldsOff = new HashSet<>();
    private volatile Map<String, Double> worldFactor = new HashMap<>();
    private volatile double extraFactor = 1;
    private volatile double globalFactor = 1;

    public SkillEngine(SkillsFyPlugin plugin) {
        this.plugin = plugin;
        placed = new Placed(plugin);
        regions = new Regions(plugin.getLogger());
        sources = new Sources(plugin, this);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(sources, plugin);
        sources.start();
        plugin.sched().globalTimer(() -> {
            antiFarm.clean();
            here.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        }, 20L * 300);
    }

    public void reload(Problems problems) {
        FileConfiguration config = plugin.getConfig();
        skills = Collections.unmodifiableMap(SkillBook.read(plugin.read("skills.yml"), problems));
        Set<String> off = new HashSet<>();
        config.getStringList("worlds.disabled").forEach(w -> off.add(w.toLowerCase(Locale.ROOT)));
        worldsOff = off;
        Map<String, Double> factors = new HashMap<>();
        ConfigurationSection y = config.getConfigurationSection("worlds.multiplier");
        if (y != null) {
            y.getValues(false).forEach((w, v) -> {
                if (v instanceof Number) {
                    factors.put(w.toLowerCase(Locale.ROOT), ((Number) v).doubleValue());
                } else {
                    problems.add("config.yml: worlds.multiplier." + w, String.valueOf(v));
                }
            });
        }
        worldFactor = factors;
        regions.configure(config.getStringList("worlds.disabled-regions"));
        extraFactor = config.getDouble("xp.extra-blocks");
        globalFactor = config.getDouble("xp.multiplier");
        antiFarm.configure(config);
        sources.reload(problems);
        here.clear();
    }

    // ---------------------------------------------------------------- questions, any thread

    /** In the order of skills.yml. */
    public Collection<Skill> skills() {
        return skills.values();
    }

    /** null when there is none. */
    public Skill skill(String id) {
        return id == null ? null : skills.get(id.toLowerCase(Locale.ROOT));
    }

    public int level(Data data, String skill) {
        Skill s = skills.get(skill);
        return s == null ? 0 : s.level(data.xp(skill));
    }

    public int level(Player player, String skill) {
        return level(plugin.data().get(player).view(), skill);
    }

    /** Sum of all levels. */
    public int power(Data data) {
        int sum = 0;
        for (Skill s : skills.values()) {
            sum += s.level(data.xp(s.id));
        }
        return sum;
    }

    /** Whether skills and perks work for him now: game mode, permission, world, region. On his thread; the answer is up to a second old. */
    public boolean allowed(Player player) {
        long now = System.currentTimeMillis();
        Here h = here.computeIfAbsent(player.getUniqueId(), id -> new Here());
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return false;
        }
        UUID world = player.getWorld().getUID();
        if (now - h.time > 1000 || !world.equals(h.world)) {
            Location at = player.getLocation();
            h.allowed = player.hasPermission("skillsfy.use") && !worldsOff.contains(player.getWorld().getName().toLowerCase(Locale.ROOT)) && !regions.listed(at);
            h.world = world;
            h.time = now;
        }
        return h.allowed;
    }

    /** Laid by a player: nothing extra may ever come out of it. Still true while its drops are made. On the thread of the block. */
    public boolean placed(Block block) {
        return placed.is(block) && !Sources.grown(block);
    }

    /** From a spawner, an egg and so on: 1 = a normal creature, less = part of the XP. On the thread of the creature. */
    public double mobFactor(Entity entity) {
        return sources.mobFactor(entity);
    }

    /** From a spawner or the like: extra drops are not for these. */
    public boolean farmed(Entity entity) {
        return sources.mobFactor(entity) < 1;
    }

    // ---------------------------------------------------------------- listening

    public void listen(LevelListener listener) {
        listeners.add(listener);
    }

    public void multiply(Multiplier multiplier) {
        multipliers.add(multiplier);
    }

    /** XP for blocks broken in this code counts with xp.extra-blocks of the config: for perks that break many blocks at once. */
    public void extra(Runnable code) {
        extra.set(extra.get() + 1);
        try {
            code.run();
        } finally {
            extra.set(extra.get() - 1);
        }
    }

    /** Whether the current thread is inside of {@link #extra}: a perk must not start another chain. */
    public boolean inExtra() {
        return extra.get() > 0;
    }

    // ---------------------------------------------------------------- XP

    /** All multipliers of now, without limits: for texts. On the thread of the player. */
    public double multiplier(Player player, String skill) {
        double all = globalFactor * worldFactor.getOrDefault(player.getWorld().getName().toLowerCase(Locale.ROOT), 1.0);
        for (Multiplier m : multipliers) {
            all *= m.of(player, skill);
        }
        return Math.max(0, all);
    }

    /**
     * XP earned by playing: with multipliers, limits and event. On the thread of the player.
     * @return what he got
     */
    public double addXp(Player player, String skillId, double amount, String reason) {
        Skill skill = skill(skillId);
        if (skill == null || !(amount > 0) || !allowed(player)) {
            return 0;
        }
        if (inExtra()) {
            amount *= extraFactor;
        }
        boolean[] told = {false};
        amount = antiFarm.limit(player.getUniqueId(), skill.id, amount, told);
        if (told[0]) {
            listeners.forEach(l -> l.onLimit(player, skill));
        }
        amount *= multiplier(player, skill.id);
        if (!(amount > 0) || Double.isInfinite(amount)) {
            return 0;
        }
        XpGainEvent event = new XpGainEvent(player, skill.id, reason, amount);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || !(event.getAmount() > 0) || Double.isInfinite(event.getAmount())) {
            return 0;
        }
        return give(plugin.data().get(player), skill, event.getAmount());
    }

    /** XP given by an admin, a reward or a scroll: exactly this much, no limits. Any thread, also for offline players. */
    public double give(Profile profile, Skill skill, double amount) {
        double[] got = {0};
        change(profile, skill, was -> {
            double now = Math.max(0, Math.min(Math.max(was, skill.total(skill.maxLevel)), was + amount));
            got[0] = now - was;
            return now;
        });
        return got[0];
    }

    /** Sets all the XP of a skill; for a level use skill.total(level). Any thread. */
    public boolean set(Profile profile, Skill skill, double xp) {
        return change(profile, skill, was -> Math.max(0, xp));
    }

    /**
     * Part of an edit: changes XP and gives the points for new levels. For data.bound(...), where the XP has to come together with
     * something else; call {@link #after} when it was done.
     */
    public void apply(Data data, Skill skill, double xp) {
        data.xp.put(skill.id, xp);
        int level = skill.level(xp);
        int paid = data.paid.getOrDefault(skill.id, 0);
        if (level > paid) {
            data.points += skill.points(paid, level);
            data.paid.put(skill.id, level);
        }
    }

    private boolean change(Profile profile, Skill skill, java.util.function.DoubleUnaryOperator to) {
        double[] was = {0};
        boolean done = profile.edit(d -> {
            was[0] = d.xp(skill.id);
            double now = to.applyAsDouble(was[0]);
            if (now == was[0]) {
                return false;
            }
            apply(d, skill, now);
            return true;
        });
        if (done) {
            after(profile, skill, was[0]);
        }
        return done;
    }

    /** Tells everybody about XP that has been changed by {@link #apply}. @param was the XP before */
    public void after(Profile profile, Skill skill, double was) {
        Player player = Bukkit.getPlayer(profile.id);
        if (player == null) {
            return; // the rewards look for new levels when he joins
        }
        double now = profile.view().xp(skill.id);
        plugin.sched().with(player, () -> {
            if (now > was) {
                listeners.forEach(l -> l.onXp(player, skill, now - was, now));
            }
        });
        int from = skill.level(was);
        int to = skill.level(now);
        if (to > from) {
            plugin.data().saved(profile, player, () -> {
                if (player.isOnline()) {
                    listeners.forEach(l -> l.onLevel(player, skill, from, to));
                    Bukkit.getPluginManager().callEvent(new SkillLevelUpEvent(player, skill.id, from, to));
                }
            });
        }
    }

    Placed placedBlocks() {
        return placed;
    }
}
