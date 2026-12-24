package me.tearsmilk.bossfy;

import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.arena.ArenaRegistry;
import me.tearsmilk.bossfy.arena.Builder;
import me.tearsmilk.bossfy.arena.Footing;
import me.tearsmilk.bossfy.arena.TempBlocks;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.command.BaseCommands;
import me.tearsmilk.bossfy.command.Commands;
import me.tearsmilk.bossfy.content.ContentModule;
import me.tearsmilk.bossfy.economy.EconomyService;
import me.tearsmilk.bossfy.fight.CombatTag;
import me.tearsmilk.bossfy.fight.Cycle;
import me.tearsmilk.bossfy.fight.DamageListener;
import me.tearsmilk.bossfy.fight.Entities;
import me.tearsmilk.bossfy.fight.FightManager;
import me.tearsmilk.bossfy.listener.BodyListener;
import me.tearsmilk.bossfy.listener.ProtectionListener;
import me.tearsmilk.bossfy.listener.WandListener;
import me.tearsmilk.bossfy.module.Module;
import me.tearsmilk.bossfy.service.ServiceModule;
import me.tearsmilk.bossfy.util.ChunkLoader;
import me.tearsmilk.bossfy.util.ConfigUpgrade;
import me.tearsmilk.bossfy.util.ContentUpgrade;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Problems;
import me.tearsmilk.bossfy.util.SafeFile;
import me.tearsmilk.bossfy.util.Sched;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** BossFy (fy-09) by tearsmilk. */
public final class BossFyPlugin extends JavaPlugin {

    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "BossFy writer"));
    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private ChunkLoader chunks;
    private Entities entities;
    private AbilityRegistry abilities;
    private BossRegistry bosses;
    private ArenaRegistry arenas;
    private TempBlocks tempBlocks;
    private Footing footing;
    private Builder builder;
    private FightManager fights;
    private Cycle cycle;
    private CombatTag combat;
    private WandListener wand;
    private Commands commands;
    private Module[] modules = {};

    @Override
    public void onEnable() {
        saveDefaultConfig();
        upgradeConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        chunks = new ChunkLoader(this, sched);
        entities = new Entities(this);
        abilities = new AbilityRegistry();
        bosses = new BossRegistry(abilities);
        arenas = new ArenaRegistry(getDataFolder(), getLogger());
        footing = new Footing(this);
        tempBlocks = new TempBlocks(this);
        builder = new Builder(this);
        fights = new FightManager(this);
        cycle = new Cycle(this);
        combat = new CombatTag(this);
        wand = new WandListener(this);
        commands = new Commands(this);
        Module[] all = {new ContentModule(this), new ServiceModule(this)};
        for (Module m : all) {
            m.load();
        }
        Problems problems = loadFiles();
        arenas.load();

        BodyListener body = new BodyListener(this);
        for (Listener l : new Listener[] {body, new DamageListener(this), new ProtectionListener(this), combat, wand, tempBlocks, builder, footing}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        BaseCommands.register(this);
        modules = all;
        for (Module m : modules) {
            m.enable();
        }
        report(problems);
        commands.register();

        body.sweepLoaded();
        tempBlocks.start();
        builder.start();
        cycle.reload();
        sched.globalTimer(this::second, 20L);
        sched.globalTimer(this::minute, 20L * 60);
        getLogger().info("BossFy " + getDescription().getVersion() + ": " + bosses.all().size() + " bosses, " + arenas.all().size() + " arenas"
                + (sched.isFolia() ? ", Folia mode" : ""));
    }

    private void second() {
        if (tempBlocks.ready()) {
            fights.tick();
            cycle.tick();
        }
    }

    private void minute() {
        economy.builtIn().save();
        tempBlocks.compact();
        builder.settle();
    }

    @Override
    public void onDisable() {
        if (fights != null) {
            fights.shutdown();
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
        writer.shutdown();
        try {
            if (!writer.awaitTermination(20, TimeUnit.SECONDS)) {
                getLogger().severe("Some files were not written in time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Fights that go on keep their boss as it was; everything else changes at once. @return mistakes in the files */
    public List<String> reloadAll() {
        reloadConfig();
        economy.builtIn().reload();
        Problems problems = loadFiles();
        cycle.reload();
        return report(problems);
    }

    /** Lets the modules read their files and logs all mistakes. */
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
        String provider = getConfig().getString("economy.provider");
        economy.configure(provider, getConfig().getDouble("economy.builtin.start-balance"));
        saveMissing("bosses.yml");
        upgrade("bosses.yml");
        Problems problems = new Problems(language);
        bosses.load(read("bosses.yml"), problems);
        return problems;
    }

    /** Settings of an older version are changed once, comments and own values stay. A file with a typo is left alone. */
    private void upgradeConfig() {
        File file = new File(getDataFolder(), "config.yml");
        try {
            String text = SafeFile.text(Files.readAllBytes(file.toPath()));
            String next = ConfigUpgrade.upgrade(text);
            if (next == null) {
                return;
            }
            new YamlConfiguration().loadFromString(text);
            new YamlConfiguration().loadFromString(next);
            SafeFile.write(file, next);
            reloadConfig();
            getLogger().info("config.yml was updated: PvP in arenas is off now (arena.pvp).");
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning("config.yml was not updated: " + e.getMessage());
        }
    }

    /** The bosses of a new version come into a file of an older one, once. A file with a typo is left alone. */
    public void upgrade(String name) {
        File file = new File(getDataFolder(), name);
        try (InputStream in = getResource(name)) {
            byte[] now = SafeFile.read(file);
            if (now == null || in == null) {
                return;
            }
            ByteArrayOutputStream bundled = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                bundled.write(part, 0, n);
            }
            ContentUpgrade next = ContentUpgrade.of(SafeFile.text(now), new String(bundled.toByteArray(), StandardCharsets.UTF_8));
            if (next == null) {
                return;
            }
            File copy = next.edited ? SafeFile.copy(file, now, "before-update") : null;
            SafeFile.write(file, next.text);
            getLogger().info(name + " was updated" + (copy == null ? "."
                    : ", your changes stay. New in it: " + (next.added.isEmpty() ? "nothing" : String.join(", ", next.added)) + ". The old file is " + copy.getName()));
        } catch (InvalidConfigurationException e) {
            getLogger().fine(name + " was not updated: " + e.getMessage()); // reported when it is read
        } catch (IOException e) {
            getLogger().warning(name + " was not updated: " + e);
        }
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

    private YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + name + ": " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    /** Run on the one thread that writes files, in order. While the server stops it runs at once. */
    public void io(Runnable task) {
        Runnable safe = () -> {
            try {
                task.run();
            } catch (RuntimeException | LinkageError e) {
                trouble("Writing", e);
            }
        };
        try {
            writer.execute(safe);
        } catch (RejectedExecutionException e) {
            safe.run();
        }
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

    public Entities entities() {
        return entities;
    }

    public AbilityRegistry abilities() {
        return abilities;
    }

    public BossRegistry bosses() {
        return bosses;
    }

    public ArenaRegistry arenas() {
        return arenas;
    }

    public TempBlocks tempBlocks() {
        return tempBlocks;
    }

    public Footing footing() {
        return footing;
    }

    public Builder builder() {
        return builder;
    }

    public FightManager fights() {
        return fights;
    }

    public Cycle cycle() {
        return cycle;
    }

    public CombatTag combat() {
        return combat;
    }

    public WandListener wand() {
        return wand;
    }

    public Commands commands() {
        return commands;
    }
}
