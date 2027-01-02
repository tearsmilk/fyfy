package me.tearsmilk.startyfy;

import me.tearsmilk.startyfy.brand.Brand;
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

    /** The same plugin under its first name is here as well. */
    private boolean twin;
    /** Why the data of the first name could not be taken over. */
    private Exception lost;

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

    private static final me.tearsmilk.startyfy.api.RubiesApi NO_RUBIES = new me.tearsmilk.startyfy.api.RubiesApi() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public long get(UUID player) {
            return 0;
        }

        @Override
        public boolean has(UUID player, long amount) {
            return false;
        }

        @Override
        public boolean take(UUID player, long amount, String reason) {
            return false;
        }

        @Override
        public boolean give(UUID player, long amount, String reason) {
            return false;
        }
    };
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
        File plugins = getDataFolder().getAbsoluteFile().getParentFile();
        for (org.bukkit.plugin.Plugin p : getServer().getPluginManager().getPlugins()) {
            if (Brand.own() && p != this && p.getName().equals(Brand.FIRST_NAME)) {
                twin = true;
                return;
            }
        }
        List<String> others = me.tearsmilk.startyfy.brand.Folder.twins(plugins, getDescription().getMain(), Brand.NAME);
        if (!others.isEmpty()) {
            lost = new IOException(String.join(", ", others) + " is this plugin under another name. Remove the one you do not want and restart, its data is found by itself");
            return;
        }
        if (Brand.own()) {
            try {
                me.tearsmilk.startyfy.brand.Folder.take(new File(plugins, Brand.FIRST_NAME), getDataFolder().getAbsoluteFile(), System.currentTimeMillis(), s -> getLogger().info(s));
            } catch (IOException | RuntimeException e) {
                lost = e;
                return;
            }
        }
        me.tearsmilk.startyfy.worlds.Chores.run(getDataFolder(), s -> getLogger().info(s));
    }

    @Override
    public void onEnable() {
        if (twin) {
            getLogger().severe(Brand.FIRST_NAME + " is installed too. Both are the same plugin: remove " + Brand.FIRST_NAME + ".jar and restart, then its data is taken over. " + Brand.NAME + " switches itself off now.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Gate gate = new Gate(this); // first: whatever goes wrong below, nobody gets in unchecked
        getServer().getPluginManager().registerEvents(gate, this);
        if (lost != null) { // with empty data anybody could take the name and the things of others
            getLogger().severe(Brand.NAME + " does not start, and nobody gets in: " + lost.getMessage() + ". Nothing has been changed.");
            gate.broken(lost);
            return;
        }
        try {
            begin();
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(java.util.logging.Level.SEVERE, "The start failed", e);
            gate.broken(e);
        }
    }

    private void begin() {
        saveMissing("config.yml");
        saveMissing("commands.yml");
        sched = new Sched(this);
        economy = new EconomyService(new File(getDataFolder(), "data"), getLogger(), this::rubies);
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
        placeholders.add("eco", this::eco);
        modules = new Modules(this);
        ModuleList.fill(this, modules);
        for (Module m : modules.all()) {
            saveMissing("modules/" + m.id + ".yml");
        }
        StartyCommand starty = new StartyCommand(this);
        getCommand(Brand.COMMAND).setExecutor(starty);
        getCommand(Brand.COMMAND).setTabCompleter(starty);
        reloadAll();
        getServer().getPluginManager().registerEvents(prompts, this); // after the login module, which looks first
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                new PapiExpansion(this, Brand.ID).register();
                if (Brand.own()) {
                    new PapiExpansion(this, Brand.FIRST_ID).register();
                }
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
        sched.globalTimer(() -> io(economy.builtIn()::sync), 20L); // the money log reaches the disk once a second also through a power cut
        long on = modules.all().stream().filter(Module::on).count();
        getLogger().info(Brand.NAME + " " + getDescription().getVersion() + ": " + on + "/" + modules.all().size() + " modules" + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        if (twin) {
            return;
        }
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
            io(economy.builtIn()::close);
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
        upgradeLines();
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

    /** Default texts that were renamed (rubies are amethysts now): lines the owner has not changed get the new words. */
    private void upgradeLines() {
        try (InputStream in = getResource("upgrade-lines.txt")) {
            if (in == null) {
                return;
            }
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                all.write(part, 0, n);
            }
            // the files of another brand name were written with that name in them: the table gets it too
            for (String name : me.tearsmilk.startyfy.util.LineUpgrade.run(getDataFolder(), Brand.text(new String(all.toByteArray(), StandardCharsets.UTF_8)), t -> getLogger().warning(t))) {
                getLogger().info(name + ": default texts brought up to date, your own lines are kept");
            }
        } catch (IOException e) {
            getLogger().warning("upgrade-lines.txt: " + e.getMessage());
        }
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
                y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).forEach(k -> into.set(k, Brand.value(y.get(k))));
            }
        }
        if (new File(getDataFolder(), file).exists()) {
            YamlConfiguration y = read(file);
            y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).forEach(k -> into.set(k, Brand.value(y.get(k))));
        }
    }

    /** Copy a bundled file into the folder of the plugin unless it is there. */
    public void saveMissing(String name) {
        File file = new File(getDataFolder(), name);
        if (file.exists() || getResource(name) == null) {
            return;
        }
        if (!Brand.own() || !name.endsWith(".yml")) {
            saveResource(name, false);
            return;
        }
        try (InputStream in = getResource(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                out.write(part, 0, n);
            }
            me.tearsmilk.startyfy.util.SafeFile.write(file, Brand.text(new String(out.toByteArray(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            trouble(name, e);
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

    /** %..._eco_balance%, %..._eco_rubies%, both also with _raw for a plain number. Any thread. */
    private String eco(org.bukkit.OfflinePlayer p, String rest) {
        boolean raw = rest.endsWith("_raw");
        String what = raw ? rest.substring(0, rest.length() - 4) : rest;
        if (what.equals("amethysts")) {
            what = "rubies"; // their new name
        }
        if (!what.equals("balance") && !what.equals("rubies")) {
            return null;
        }
        me.tearsmilk.startyfy.economy.Economy e = p == null ? null : economy.resolve(what.equals("rubies") ? "rubies" : null);
        double has = e == null ? 0 : e.balance(p);
        long sum = Double.isNaN(has) ? 0 : (long) Math.floor(has);
        String separator = modules.get("stats") == null ? null : modules.get("stats").conf().getString("number-separator");
        return raw ? String.valueOf(sum) : me.tearsmilk.startyfy.util.Numbers.of(sum, separator == null ? "," : separator);
    }

    /** The second currency; never null. */
    public me.tearsmilk.startyfy.api.RubiesApi rubies() {
        Module m = modules == null ? null : modules.get("rubies");
        return m instanceof me.tearsmilk.startyfy.api.RubiesApi && m.on() ? (me.tearsmilk.startyfy.api.RubiesApi) m : NO_RUBIES;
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
