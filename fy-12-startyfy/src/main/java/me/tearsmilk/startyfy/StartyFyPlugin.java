package me.tearsmilk.startyfy;

import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.command.StartyCommand;
import me.tearsmilk.startyfy.economy.EconomyService;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.MenuListener;
import me.tearsmilk.startyfy.hook.PapiExpansion;
import me.tearsmilk.startyfy.hook.Placeholders;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.module.Modules;
import me.tearsmilk.startyfy.service.Gate;
import me.tearsmilk.startyfy.service.Lands;
import me.tearsmilk.startyfy.service.Licences;
import me.tearsmilk.startyfy.service.Logins;
import me.tearsmilk.startyfy.service.Names;
import me.tearsmilk.startyfy.service.Prompts;
import me.tearsmilk.startyfy.service.Skins;
import me.tearsmilk.startyfy.service.Travel;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.Sched;
import org.bukkit.Location;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;

/** StartyFy (fy-12) by tearsmilk. Everything it does is in the modules, see {@link ModuleList}. */
public final class StartyFyPlugin extends JavaPlugin {

    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "StartyFy writer"));
    private final ExecutorService workers = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "StartyFy worker " + ThreadLocalRandom.current().nextInt(1000));
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService askers = new java.util.concurrent.ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>(200), r -> {
        Thread t = new Thread(r, "StartyFy asker");
        t.setDaemon(true);
        return t;
    });
    private final Placeholders placeholders = new Placeholders();
    private volatile Messages messages;
    private Sched sched;
    private EconomyService economy;
    private Commands commands;
    private Modules modules;
    private MenuListener menus;
    private Icons icons;
    private Prompts prompts;
    private Names names;

    private volatile Logins logins = p -> true;
    private volatile Licences licences = NO_LICENCES;
    private me.tearsmilk.startyfy.identity.Identities identities;
    private volatile Lands lands = OPEN_LANDS;
    private volatile Skins skins = NO_SKINS;
    private volatile java.util.function.Function<String, Location> warps = n -> null;
    private volatile Travel travel = this::plainTravel;
    private volatile Predicate<Player> mayTalk = p -> true;
    private volatile BiPredicate<UUID, UUID> ignores = (a, b) -> false;
    private volatile Supplier<Location> spawn = () -> null;

    private static final Licences NO_LICENCES = new Licences() {
        @Override
        public boolean proven(Player player) {
            return false;
        }

        @Override
        public boolean arriving(String name, String ip) {
            return false;
        }

        @Override
        public boolean bound(String name) {
            return false;
        }
    };
    private static final Lands OPEN_LANDS = new Lands() {
        @Override
        public boolean mayBuild(Player player, Location at) {
            return true;
        }

        @Override
        public boolean mayEnter(Player player, Location at) {
            return true;
        }
    };
    private static final Skins NO_SKINS = new Skins() {
        @Override
        public CompletableFuture<me.tearsmilk.startyfy.util.Skin> find(String name) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public me.tearsmilk.startyfy.util.Skin of(Player player) {
            return null;
        }
    };

    @Override
    public void onLoad() { // no world is loaded yet
        me.tearsmilk.startyfy.worlds.Chores.run(getDataFolder(), s -> getLogger().info(s));
    }

    @Override
    public void onEnable() {
        Gate gate = new Gate(this); // first: whatever goes wrong below, nobody gets in unchecked
        getServer().getPluginManager().registerEvents(gate, this);
        try {
            begin();
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(java.util.logging.Level.SEVERE, "The start failed", e);
            gate.broken(e);
        }
    }

    private void begin() {
        saveDefaultConfig();
        saveMissing("commands.yml");
        sched = new Sched(this);
        economy = new EconomyService(new File(getDataFolder(), "data"), getLogger());
        commands = new Commands(this);
        icons = new Icons(this);
        menus = new MenuListener(this);
        prompts = new Prompts(this);
        names = new Names(this);
        getServer().getPluginManager().registerEvents(names, this);
        try {
            identities = new me.tearsmilk.startyfy.identity.Identities(this);
        } catch (IOException e) {
            throw new IllegalStateException("data/identity.txt: " + e.getMessage(), e);
        }
        getServer().getPluginManager().registerEvents(identities, this);
        identities.watchLogins();
        identities.add("money", economy.builtIn()::move);
        getServer().getPluginManager().registerEvents(menus, this);
        modules = new Modules(this);
        ModuleList.fill(this, modules);
        for (Module m : modules.all()) {
            saveMissing("modules/" + m.id + ".yml");
        }
        StartyCommand starty = new StartyCommand(this);
        getCommand("starty").setExecutor(starty);
        getCommand("starty").setTabCompleter(starty);
        reloadAll();
        getServer().getPluginManager().registerEvents(prompts, this); // after the login module, which looks first
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                new PapiExpansion(this).register();
            } catch (RuntimeException | LinkageError e) {
                trouble("PlaceholderAPI", e);
            }
        }
        sched.globalLater(() -> {
            Problems problems = new Problems("en_en");
            modules.settle(problems);
            identities.start();
            commands.started();
        }, 1L);
        sched.globalTimer(() -> io(economy.builtIn()::save), 20L * 60);
        long on = modules.all().stream().filter(Module::on).count();
        getLogger().info("StartyFy " + getDescription().getVersion() + ": " + on + "/" + modules.all().size() + " modules" + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        if (modules != null) {
            modules.stopAll();
        }
        if (menus != null) {
            menus.closeAll(true);
        }
        workers.shutdownNow();
        askers.shutdownNow();
        if (economy != null) {
            io(economy.builtIn()::save);
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(20, TimeUnit.SECONDS)) {
                getLogger().severe("Some files were not written in time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Settings, texts, menus, modules. Global thread. @return mistakes in the files */
    public List<String> reloadAll() {
        reloadConfig();
        String language = getConfig().getString("language").toLowerCase(Locale.ROOT);
        if (getResource("lang/" + language + "/core.yml") == null && !new File(getDataFolder(), "lang/" + language).isDirectory()) {
            getLogger().warning("lang/" + language + " not found, using ru_ru");
            language = "ru_ru";
        }
        Problems problems = new Problems(language);
        YamlConfiguration texts = new YamlConfiguration();
        YamlConfiguration looks = new YamlConfiguration();
        merge(texts, "lang/" + language + "/core.yml", "lang/en_en/core.yml");
        merge(looks, "menus/core.yml", null);
        for (Module m : modules.all()) {
            merge(texts, "lang/" + language + "/" + m.id + ".yml", "lang/en_en/" + m.id + ".yml");
            merge(looks, "menus/" + m.id + ".yml", null);
        }
        messages = new Messages(texts);
        icons.load(looks);
        economy.configure(getConfig().getString("economy.provider"), getConfig().getDouble("economy.builtin.start-balance"));
        economy.builtIn().retry();
        modules.apply(problems);
        identities.again(0);
        problems.list().forEach(p -> getLogger().warning(p));
        return problems.list();
    }

    /** Copies the file into the folder when it is missing and adds everything it says, and what it does not say from the bundled one. */
    private void merge(YamlConfiguration into, String file, String other) {
        boolean bundled = getResource(file) != null;
        if (bundled) {
            saveMissing(file);
        }
        for (String name : new String[] {bundled ? null : other, bundled ? file : null}) {
            if (name != null) {
                YamlConfiguration y = bundled(name);
                y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).forEach(k -> into.set(k, y.get(k)));
            }
        }
        if (new File(getDataFolder(), file).exists()) {
            YamlConfiguration y = read(file);
            y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).forEach(k -> into.set(k, y.get(k)));
        }
    }

    /** Copy a bundled file into the folder of the plugin unless it is there. */
    public void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists() && getResource(name) != null) {
            saveResource(name, false);
        }
    }

    /** A settings file of the owner; keys missing there come from the bundled one, so use getX(path) without a default. */
    public YamlConfiguration settings(String name) {
        YamlConfiguration yaml = read(name);
        yaml.setDefaults(bundled(name));
        return yaml;
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    public YamlConfiguration read(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(getDataFolder(), name));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error, the default settings are used until it is fixed: " + e.getMessage());
            return bundled(name);
        }
        return yaml;
    }

    public YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + name + ": " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    private void plainTravel(Player player, Location to, Runnable arrived) {
        Compat.teleport(player, to).thenAccept(ok -> {
            if (ok && arrived != null) {
                sched.with(player, arrived);
            }
        });
    }

    /** Run on the one thread that writes files, in order. While the server stops it runs at once. */
    public void io(Runnable task) {
        Runnable safe = guarded("Writing", task);
        try {
            writer.execute(safe);
        } catch (RejectedExecutionException e) {
            safe.run();
        }
    }

    /** Slow things without Bukkit: password hashes, the network, big calculations. Dropped while the server stops. */
    public void work(Runnable task) {
        try {
            workers.execute(guarded("Background work", task));
        } catch (RejectedExecutionException e) {
            getLogger().fine("Stopping, background work dropped");
        }
    }

    /** Questions to other servers. They may take seconds, a password must not wait for them. @throws RejectedExecutionException when too many wait */
    public void net(Runnable task) {
        askers.execute(guarded("A question to another server", task));
    }

    private Runnable guarded(String what, Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException | LinkageError e) {
                trouble(what, e);
            }
        };
    }

    /** An error that does not stop anything but has to be seen. */
    public void trouble(String what, Throwable e) {
        getLogger().log(Level.SEVERE, what + ": " + e, e);
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public EconomyService economy() {
        return economy;
    }

    public Commands commands() {
        return commands;
    }

    public Modules modules() {
        return modules;
    }

    public MenuListener menus() {
        return menus;
    }

    public Icons icons() {
        return icons;
    }

    public Prompts prompts() {
        return prompts;
    }

    /** Everybody who has ever played here, by name. */
    public Names names() {
        return names;
    }

    public Placeholders placeholders() {
        return placeholders;
    }

    public Logins logins() {
        return logins;
    }

    /** null = back to "everybody has passed". */
    public void logins(Logins next) {
        logins = next == null ? p -> true : next;
    }

    /** Who has got the UUID of his licence. */
    public me.tearsmilk.startyfy.identity.Identities identities() {
        return identities;
    }

    public Licences licences() {
        return licences;
    }

    public void licences(Licences next) {
        licences = next == null ? NO_LICENCES : next;
    }

    public Lands lands() {
        return lands;
    }

    public void lands(Lands next) {
        lands = next == null ? OPEN_LANDS : next;
    }

    public Skins skins() {
        return skins;
    }

    public void skins(Skins next) {
        skins = next == null ? NO_SKINS : next;
    }

    /** Where new players start: the spawn of the base module, else the one of the first world. A copy. Any thread. */
    public Location spawn() {
        Location own = spawn.get();
        return own != null && own.getWorld() != null ? own.clone() : getServer().getWorlds().get(0).getSpawnLocation().add(0.5, 0, 0.5);
    }

    public void spawn(Supplier<Location> next) {
        spawn = next == null ? () -> null : next;
    }

    /** The place of a warp, or null: there is none, or its world is not loaded. Any thread. */
    public Location warp(String name) {
        return warps.apply(name.toLowerCase(java.util.Locale.ROOT));
    }

    public void warps(java.util.function.Function<String, Location> next) {
        warps = next == null ? n -> null : next;
    }

    /** Whether this player may write to others now; the chat module tells him why not. */
    public boolean mayTalk(Player player) {
        return mayTalk.test(player);
    }

    public void mayTalk(Predicate<Player> next) {
        mayTalk = next == null ? p -> true : next;
    }

    /** Whether the first one does not want to read the second one. */
    public boolean ignores(UUID who, UUID whom) {
        return ignores.test(who, whom);
    }

    public void ignores(BiPredicate<UUID, UUID> next) {
        ignores = next == null ? (a, b) -> false : next;
    }

    public Travel travel() {
        return travel;
    }

    public void travel(Travel next) {
        travel = next == null ? this::plainTravel : next;
    }
}
