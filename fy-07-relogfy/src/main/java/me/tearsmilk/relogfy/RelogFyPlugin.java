package me.tearsmilk.relogfy;

import me.tearsmilk.relogfy.action.Actions;
import me.tearsmilk.relogfy.api.RelogFyApi;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import me.tearsmilk.relogfy.combat.ApiImpl;
import me.tearsmilk.relogfy.combat.Attackers;
import me.tearsmilk.relogfy.combat.CombatService;
import me.tearsmilk.relogfy.combat.Cooldowns;
import me.tearsmilk.relogfy.combat.HitListener;
import me.tearsmilk.relogfy.combat.KillListener;
import me.tearsmilk.relogfy.combat.Newbies;
import me.tearsmilk.relogfy.combat.Restrictions;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.command.RelogCommand;
import me.tearsmilk.relogfy.display.Display;
import me.tearsmilk.relogfy.display.Wall;
import me.tearsmilk.relogfy.economy.EconomyService;
import me.tearsmilk.relogfy.economy.Money;
import me.tearsmilk.relogfy.hook.PapiExpansion;
import me.tearsmilk.relogfy.hook.Zones;
import me.tearsmilk.relogfy.leave.Bodies;
import me.tearsmilk.relogfy.leave.LeaveService;
import me.tearsmilk.relogfy.leave.Pending;
import me.tearsmilk.relogfy.stats.Stats;
import me.tearsmilk.relogfy.util.ConfigUpgrade;
import me.tearsmilk.relogfy.util.IdentityMoves;
import me.tearsmilk.relogfy.util.Messages;
import me.tearsmilk.relogfy.util.Sched;
import me.tearsmilk.relogfy.util.YamlFiles;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** RelogFy (fy-07) by tearsmilk. */
public final class RelogFyPlugin extends JavaPlugin {

    private static final int STEP_TICKS = 4;

    private Sched sched;
    private volatile Messages messages;
    private volatile Settings settings;
    private EconomyService economy;
    private Money money;
    private Stats stats;
    private Pending pending;
    private Zones zones;
    private Attackers attackers;
    private CombatService combat;
    private Newbies newbies;
    private Restrictions restrictions;
    private Cooldowns cooldowns;
    private KillListener kills;
    private Display display;
    private Wall wall;
    private Actions actions;
    private Bodies bodies;
    private LeaveService leaving;
    private final Map<String, Long> throttles = new ConcurrentHashMap<>();
    private long ticks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        upgradeConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        money = new Money(this);
        stats = new Stats(getDataFolder(), getLogger());
        pending = new Pending(getDataFolder(), getLogger());
        zones = new Zones(getLogger());
        attackers = new Attackers();
        combat = new CombatService(this);
        newbies = new Newbies(this);
        restrictions = new Restrictions(this);
        cooldowns = new Cooldowns(this);
        kills = new KillListener(this);
        display = new Display(this);
        wall = new Wall(this);
        actions = new Actions(this);
        bodies = new Bodies(this);
        leaving = new LeaveService(this);
        loadFiles();
        zones.connect();

        IdentityMoves.start(this, (from, to) -> {
            boolean money = economy.builtIn().move(from, to);
            return CompletableFuture.completedFuture(IdentityMoves.what("money", money, "statistics", stats.move(from, to), "penalties of his last fight", leaving.move(from, to)));
        });
        for (Listener l : new Listener[] {attackers, new HitListener(this), restrictions, cooldowns, kills, bodies, leaving}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        PluginCommand command = getCommand("relog");
        RelogCommand executor = new RelogCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        getServer().getServicesManager().register(RelogFyApi.class, new ApiImpl(this), this, ServicePriority.Normal);
        boolean papi = getServer().getPluginManager().isPluginEnabled("PlaceholderAPI") && new PapiExpansion(this).register();
        for (Player player : getServer().getOnlinePlayers()) { // enabled on a running server
            sched.run(player, () -> newbies.join(player));
        }
        sched.globalTimer(this::step, STEP_TICKS);
        getLogger().info("RelogFy " + getDescription().getVersion() + (sched.isFolia() ? ", Folia mode" : "")
                + (zones.available() ? ", WorldGuard" : "") + (papi ? ", PlaceholderAPI" : ""));
        if (settings.sidebar && !display.sidebar().supported()) {
            getLogger().info("This server has no scoreboard API: the action bar and the boss bar are used instead of the sidebar");
        }
    }

    @Override
    public void onDisable() {
        if (leaving == null) {
            return; // did not start
        }
        if (!sched.isFolia()) { // on Folia the regions have stopped by now, nothing to give back
            for (Tag tag : new ArrayList<>(combat.all())) {
                Player player = Bukkit.getPlayer(tag.id);
                if (player != null) {
                    display.stop(player);
                    restrictions.release(player);
                    cooldowns.clear(player);
                }
            }
        }
        bodies.removeAll();
        stats.save();
        pending.retry();
        economy.builtIn().save();
    }

    private void step() {
        ticks += STEP_TICKS;
        long now = ticks;
        for (Tag tag : combat.all()) {
            Player player = Bukkit.getPlayer(tag.id);
            if (player == null) {
                if (!tag.active()) {
                    combat.drop(tag); // tagged while he was leaving
                }
                continue; // being removed by the quit event
            }
            sched.run(player, () -> {
                if (!tag.active()) {
                    combat.untag(player, RelogUntagEvent.Reason.TIME);
                } else if (combat.get(tag.id) == tag && !player.isDead()) {
                    if (sched.isFolia()) {
                        restrictions.watchJumps(player, tag);
                    } else if (zones.available()) {
                        restrictions.watchRide(player, tag);
                    }
                    restrictions.keepOnTheGround(player);
                    display.tick(player, tag, now);
                    wall.update(player, now % 40 == 0);
                }
            });
        }
        if (now % 20 == 0) {
            bodies.tick();
            leaving.tick();
            cooldowns.tick();
        }
        if (now % 1200 == 0) {
            long time = Tag.now();
            throttles.values().removeIf(until -> until <= time);
            stats.save();
            pending.retry();
            economy.builtIn().save();
        }
    }

    public void reloadAll() {
        upgradeConfig();
        reloadConfig();
        economy.builtIn().reload();
        loadFiles();
        zones.connect();
        combat.forgetTimes();
        for (Tag tag : combat.all()) {
            Player player = Bukkit.getPlayer(tag.id);
            if (player != null) {
                sched.run(player, () -> {
                    display.stop(player);
                    wall.clear(player);
                    display.start(player, tag);
                });
            }
        }
    }

    /** Once for a config.yml of an older version. Before the file is read. */
    private void upgradeConfig() {
        File file = new File(getDataFolder(), "config.yml");
        try {
            String text = YamlFiles.text(Files.readAllBytes(file.toPath()));
            String next = ConfigUpgrade.upgrade(text);
            if (next != null && YamlFiles.save(next, file, getLogger())) {
                getLogger().info("config.yml was updated to version 2: ender pearls and elytra are free in combat,"
                        + " unless you had set other values yourself");
            }
        } catch (NoSuchFileException e) {
            // deleted by hand: the bundled values are used
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning("config.yml was not updated: " + e.getMessage());
        }
    }

    private void loadFiles() {
        settings = new Settings(getConfig(), getLogger());
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        saveMissing("messages_ru_ru.yml");
        saveMissing("messages_en_en.yml");
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
        }
        YamlConfiguration texts = read(file);
        String bundled = getResource(file) != null ? file : "messages_en_en.yml";
        try (InputStream in = getResource(bundled)) {
            texts.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + bundled + ": " + e.getMessage());
        }
        messages = new Messages(texts);
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D));
        for (String path : new String[] {"economy.provider", "leave.punishment.currency", "reward.currency"}) {
            if (!economy.knows(getConfig().getString(path))) {
                getLogger().warning("config.yml: " + path + " has an unknown value '" + getConfig().getString(path) + "'");
            }
        }
        for (String path : new String[] {"hooks.tag", "hooks.untag", "hooks.leave", "hooks.kill", "leave.punishment.commands"}) {
            actions.check(path, getConfig().getStringList(path));
        }
    }

    private void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    private YamlConfiguration read(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(getDataFolder(), name));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error, the default texts are used until it is fixed: " + e.getMessage());
            InputStream in = getResource(name);
            if (in != null) {
                return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        }
        return yaml;
    }

    /** Formatted text to the console and everybody online. */
    public void broadcast(String text) {
        Bukkit.getConsoleSender().sendMessage(text);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(text);
        }
    }

    /** @return true when this message has not been shown to the player for the given time */
    public boolean throttle(Player player, String key, long millis) {
        long now = Tag.now();
        Long until = throttles.get(player.getUniqueId() + key);
        if (until != null && until > now) {
            return false;
        }
        throttles.put(player.getUniqueId() + key, now + millis);
        return true;
    }

    /** Kills per death with two digits. */
    public String ratio(UUID player) {
        int kills = stats.get(player, Stats.Kind.KILLS);
        int deaths = stats.get(player, Stats.Kind.DEATHS);
        return String.format(Locale.ROOT, "%.2f", kills / (double) Math.max(1, deaths));
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public Settings settings() {
        return settings;
    }

    public EconomyService economy() {
        return economy;
    }

    public Money money() {
        return money;
    }

    public Stats stats() {
        return stats;
    }

    public Pending pending() {
        return pending;
    }

    public Zones zones() {
        return zones;
    }

    public Attackers attackers() {
        return attackers;
    }

    public CombatService combat() {
        return combat;
    }

    public Newbies newbies() {
        return newbies;
    }

    public Restrictions restrictions() {
        return restrictions;
    }

    public Cooldowns cooldowns() {
        return cooldowns;
    }

    public KillListener kills() {
        return kills;
    }

    public Display display() {
        return display;
    }

    public Wall wall() {
        return wall;
    }

    public Actions actions() {
        return actions;
    }

    public Bodies bodies() {
        return bodies;
    }

    public LeaveService leaving() {
        return leaving;
    }
}
