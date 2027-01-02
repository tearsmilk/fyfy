package me.tearsmilk.skillsfy;

import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.core.Gui;
import me.tearsmilk.skillsfy.core.Module;
import me.tearsmilk.skillsfy.economy.EconomyService;
import me.tearsmilk.skillsfy.data.DataService;
import me.tearsmilk.skillsfy.engine.SkillEngine;
import me.tearsmilk.skillsfy.gui.GuiModule;
import me.tearsmilk.skillsfy.perk.FeatureModule;
import me.tearsmilk.skillsfy.util.Messages;
import me.tearsmilk.skillsfy.util.Problems;
import me.tearsmilk.skillsfy.util.Sched;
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
import java.util.logging.Level;

/** SkillsFy (fy-11) by tearsmilk. */
public final class SkillsFyPlugin extends JavaPlugin {

    private static SkillsFyPlugin instance;

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private DataService data;
    private SkillEngine engine;
    private Features features;
    private Gui gui;
    private Module[] running = {};

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        Problems problems = loadFiles();
        data = new DataService(this);
        engine = new SkillEngine(this);
        features = new FeatureModule(this);
        gui = new GuiModule(this);
        data.reload();
        engine.reload(problems);
        data.start();
        engine.start();
        running = new Module[] {features, gui};
        for (Module m : running) {
            m.enable();
        }
        report(problems);
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        getLogger().info("SkillsFy " + getDescription().getVersion() + " is ready" + (sched.isFolia() ? ", Folia mode" : "") + ".");
    }

    @Override
    public void onDisable() {
        for (int i = running.length - 1; i >= 0; i--) { // the windows first
            try {
                running[i].disable();
            } catch (RuntimeException | LinkageError e) {
                trouble("Shutdown of " + running[i].getClass().getSimpleName(), e);
            }
        }
        if (data != null) {
            data.stop();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    /** @return mistakes in the files */
    public List<String> reloadAll() {
        reloadConfig();
        Problems problems = loadFiles();
        data.reload();
        engine.reload(problems);
        return report(problems);
    }

    private List<String> report(Problems problems) {
        for (Module m : running) {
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
        saveMissing("skills.yml");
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
        return new Problems(language);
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

    public YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + name + ": " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    /** An error that does not stop anything but has to be seen. */
    public void trouble(String what, Throwable e) {
        getLogger().log(Level.SEVERE, what + ": " + e, e);
    }

    public static SkillsFyPlugin get() {
        return instance;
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

    public DataService data() {
        return data;
    }

    public SkillEngine engine() {
        return engine;
    }

    public Features features() {
        return features;
    }

    public Gui gui() {
        return gui;
    }
}
