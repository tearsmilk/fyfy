package me.tearsmilk.eventyfy;

import me.tearsmilk.eventyfy.command.BaseCommands;
import me.tearsmilk.eventyfy.command.Commands;
import me.tearsmilk.eventyfy.economy.EconomyService;
import me.tearsmilk.eventyfy.eruption.Eruptions;
import me.tearsmilk.eventyfy.event.CombatTag;
import me.tearsmilk.eventyfy.event.Cycle;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Ground;
import me.tearsmilk.eventyfy.event.Points;
import me.tearsmilk.eventyfy.event.Teleports;
import me.tearsmilk.eventyfy.event.VolcanoService;
import me.tearsmilk.eventyfy.gui.UiModule;
import me.tearsmilk.eventyfy.hook.Lands;
import me.tearsmilk.eventyfy.kind.KindRegistry;
import me.tearsmilk.eventyfy.loot.LootModule;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.terrain.Mountains;
import me.tearsmilk.eventyfy.tree.Presents;
import me.tearsmilk.eventyfy.util.ChunkLoader;
import me.tearsmilk.eventyfy.util.IdentityMoves;
import me.tearsmilk.eventyfy.util.Messages;
import me.tearsmilk.eventyfy.util.OwnedYaml;
import me.tearsmilk.eventyfy.util.SafeFile;
import me.tearsmilk.eventyfy.util.Problems;
import me.tearsmilk.eventyfy.util.Sched;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** EventyFy (fy-10) by tearsmilk. */
public final class EventyFyPlugin extends JavaPlugin {

    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "EventyFy writer"));
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "EventyFy worker"));
    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private ChunkLoader chunks;
    private Lands lands;
    private KindRegistry kinds;
    private Points points;
    private volatile Ground ground;
    private VolcanoService volcanoes;
    private Cycle cycle;
    private CombatTag combat;
    private Teleports teleports;
    private Commands commands;
    private Mountains mountains;
    private Eruptions eruptions;
    private Presents presents;
    private LootModule loot;
    private Stats stats;
    private Module[] modules = {};

    @Override
    public void onEnable() {
        if (!alone()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        chunks = new ChunkLoader(this, sched);
        lands = new Lands(getLogger());
        kinds = new KindRegistry(e -> e == EventType.TREE ? presents : eruptions);
        points = new Points(getDataFolder(), getLogger());
        volcanoes = new VolcanoService(this);
        cycle = new Cycle(this);
        combat = new CombatTag(this);
        teleports = new Teleports(this);
        commands = new Commands(this);
        mountains = new Mountains(this);
        stats = new Stats(this);
        loot = new LootModule(this);
        eruptions = new Eruptions(this);
        presents = new Presents(this);
        Module[] all = {mountains, stats, loot, eruptions, presents, new UiModule(this)};
        for (Module m : all) {
            m.load();
        }
        Problems problems = loadFiles();
        points.load();
        IdentityMoves.start(this, this::newId);
        getServer().getPluginManager().registerEvents(combat, this);
        getServer().getPluginManager().registerEvents(teleports, this);
        getServer().getPluginManager().registerEvents(volcanoes.guide(), this);
        BaseCommands.register(this);
        modules = all;
        for (Module m : modules) {
            m.enable();
        }
        report(problems);
        commands.register();
        cycle.reload();
        sched.globalTimer(this::second, 20L);
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        getLogger().info("EventyFy " + getDescription().getVersion() + ": " + kinds.all(EventType.VOLCANO).size() + " volcanoes, " + kinds.all(EventType.TREE).size() + " trees"
                + (sched.isFolia() ? ", Folia mode" : ""));
    }

    /** The player has a new id. Every part is complete by itself and may be repeated, so a crash in between does no harm. */
    private CompletableFuture<String> newId(UUID from, UUID to) {
        CompletableFuture<String> all = new CompletableFuture<>();
        loot.claims().calm(from, to, () -> {
            try {
                boolean rewards = loot.claims().move(from, to);
                if (rewards) {
                    loot.claims().moved(to);
                }
                boolean money = economy.builtIn().move(from, to);
                all.complete(IdentityMoves.what("money", money, "statistics", stats.move(from, to), "rewards", rewards));
            } catch (IOException | RuntimeException | LinkageError e) {
                all.completeExceptionally(e);
            }
        });
        return all;
    }

    /** EventyFy is VolcanoFy under a new name: both at once would build two events over each other. */
    private boolean alone() {
        if (getServer().getPluginManager().getPlugin("VolcanoFy") != null) {
            getLogger().severe("VolcanoFy is still installed. EventyFy contains it: stop the server, delete VolcanoFy.jar (leave the folder plugins/VolcanoFy,"
                    + " its data is taken over) and start again. EventyFy stays off until then.");
            return false;
        }
        try {
            new Takeover(getDataFolder(), this::text, getLogger()).run();
            return true;
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "The data of VolcanoFy could not be copied, so EventyFy does not start: it would begin without your players, money"
                    + " and rewards. Nothing of the old data is changed. Correct the cause and start again: " + e, e);
            return false;
        }
    }

    /** A file inside the jar as text, null when there is none. */
    private String text(String name) {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                out.write(part, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void second() {
        try {
            volcanoes.tick();
            cycle.tick();
        } catch (RuntimeException | LinkageError e) {
            trouble("Timer", e);
        }
    }

    @Override
    public void onDisable() {
        if (volcanoes != null) {
            volcanoes.shutdown();
        }
        for (Module m : modules) {
            try {
                m.disable();
            } catch (RuntimeException | LinkageError e) {
                trouble("Shutdown of " + m.getClass().getSimpleName(), e);
            }
        }
        if (economy != null) {
            economy.builtIn().save();
        }
        worker.shutdownNow();
        writer.shutdown();
        try {
            if (!writer.awaitTermination(20, TimeUnit.SECONDS)) {
                getLogger().severe("Some files were not written in time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Global thread. A volcano that is active keeps its kind as it was; everything else changes at once. @return mistakes in the files */
    public List<String> reloadAll() {
        reloadConfig();
        Problems problems = loadFiles();
        points.load();
        economy.builtIn().reload();
        cycle.reload();
        return report(problems);
    }

    private List<String> report(Problems problems) {
        for (Module m : modules) {
            m.reload(problems);
        }
        List<String> list = problems.list();
        list.forEach(p -> getLogger().warning(p));
        return list;
    }

    private Problems loadFiles() {
        checkLetters("config.yml");
        String language = getConfig().getString("language").toLowerCase(Locale.ROOT);
        saveMissing("messages_ru_ru.yml");
        saveMissing("messages_en_en.yml");
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
            language = "ru_ru";
        }
        YamlConfiguration texts = read(file);
        texts.setDefaults(bundled(getResource(file) != null ? file : "messages_en_en.yml"));
        messages = new Messages(texts);
        economy.configure(getConfig().getString("economy.provider"), getConfig().getDouble("economy.builtin.start-balance"));
        Problems problems = new Problems(language);
        ground = new Ground(getConfig().getConfigurationSection("place"));
        Map<EventType, ConfigurationSection> files = new EnumMap<>(EventType.class);
        for (EventType e : EventType.values()) {
            saveMissing(e.file);
            files.put(e, read(e.file));
        }
        kinds.load(files, getConfig().getConfigurationSection("events"), problems);
        return problems;
    }

    /** Copy a bundled file into the folder of the plugin unless it is there. */
    public void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    /** A file in another encoding still works, only its letters are wrong. These files are never written. */
    private void checkLetters(String name) {
        try {
            byte[] content = SafeFile.read(new File(getDataFolder(), name));
            if (content != null) {
                SafeFile.text(content);
            }
        } catch (InvalidConfigurationException e) {
            getLogger().severe(name + ": letters are shown wrong, " + e.getMessage());
        } catch (IOException e) {
            getLogger().severe("Could not read " + name + ": " + e);
        }
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    public YamlConfiguration read(String name) {
        checkLetters(name);
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(getDataFolder(), name));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(OwnedYaml.problem(name, getResource(name) != null, e));
            return bundled(name);
        }
        return yaml;
    }

    /** The file inside the jar; empty when there is none. */
    public YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + name + ": " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    /** Run on the one thread that writes files, in order. While the server stops it runs at once. */
    public void io(Runnable task) {
        try {
            writer.execute(safe("Writing", task));
        } catch (RejectedExecutionException e) {
            safe("Writing", task).run();
        }
    }

    /** Heavy calculations without the Bukkit API, one after another off the server threads. Dropped when the plugin is disabled. */
    public void work(Runnable task) {
        try {
            worker.execute(safe("Calculation", task));
        } catch (RejectedExecutionException ignored) {
            // the server stops
        }
    }

    private Runnable safe(String what, Runnable task) {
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

    public ChunkLoader chunks() {
        return chunks;
    }

    public Lands lands() {
        return lands;
    }

    public KindRegistry kinds() {
        return kinds;
    }

    public Points points() {
        return points;
    }

    public Ground ground() {
        return ground;
    }

    public VolcanoService volcanoes() {
        return volcanoes;
    }

    public Cycle cycle() {
        return cycle;
    }

    public CombatTag combat() {
        return combat;
    }

    public Teleports teleports() {
        return teleports;
    }

    public Commands commands() {
        return commands;
    }

    public Mountains mountains() {
        return mountains;
    }

    public Eruptions eruptions() {
        return eruptions;
    }

    public Presents presents() {
        return presents;
    }

    public LootModule loot() {
        return loot;
    }

    public Stats stats() {
        return stats;
    }
}
