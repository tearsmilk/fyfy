package me.tearsmilk.volcanofy;

import me.tearsmilk.volcanofy.command.BaseCommands;
import me.tearsmilk.volcanofy.command.Commands;
import me.tearsmilk.volcanofy.economy.EconomyService;
import me.tearsmilk.volcanofy.eruption.Eruptions;
import me.tearsmilk.volcanofy.event.CombatTag;
import me.tearsmilk.volcanofy.event.Cycle;
import me.tearsmilk.volcanofy.event.Ground;
import me.tearsmilk.volcanofy.event.Points;
import me.tearsmilk.volcanofy.event.Teleports;
import me.tearsmilk.volcanofy.event.VolcanoService;
import me.tearsmilk.volcanofy.gui.UiModule;
import me.tearsmilk.volcanofy.hook.Lands;
import me.tearsmilk.volcanofy.kind.KindRegistry;
import me.tearsmilk.volcanofy.loot.LootModule;
import me.tearsmilk.volcanofy.module.Module;
import me.tearsmilk.volcanofy.stats.Stats;
import me.tearsmilk.volcanofy.terrain.Mountains;
import me.tearsmilk.volcanofy.util.ChunkLoader;
import me.tearsmilk.volcanofy.util.Messages;
import me.tearsmilk.volcanofy.util.Problems;
import me.tearsmilk.volcanofy.util.Sched;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** VolcanoFy (fy-10) by tearsmilk. */
public final class VolcanoFyPlugin extends JavaPlugin {

    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "VolcanoFy writer"));
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "VolcanoFy worker"));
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
    private LootModule loot;
    private Stats stats;
    private Module[] modules = {};

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        chunks = new ChunkLoader(this, sched);
        lands = new Lands(getLogger());
        kinds = new KindRegistry();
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
        Module[] all = {mountains, stats, loot, eruptions, new UiModule(this)};
        for (Module m : all) {
            m.load();
        }
        Problems problems = loadFiles();
        points.load();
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
        getLogger().info("VolcanoFy " + getDescription().getVersion() + ": " + kinds.all().size() + " volcanoes"
                + (sched.isFolia() ? ", Folia mode" : ""));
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
        saveMissing("volcanoes.yml");
        kinds.load(read("volcanoes.yml"), problems);
        return problems;
    }

    /** Copy a bundled file into the folder of the plugin unless it is there. */
    public void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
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

    public LootModule loot() {
        return loot;
    }

    public Stats stats() {
        return stats;
    }
}
