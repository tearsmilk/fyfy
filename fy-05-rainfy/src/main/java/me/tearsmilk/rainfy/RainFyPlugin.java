package me.tearsmilk.rainfy;

import me.tearsmilk.rainfy.action.ActionRegistry;
import me.tearsmilk.rainfy.action.Actions;
import me.tearsmilk.rainfy.action.CoreActions;
import me.tearsmilk.rainfy.action.CoreConditions;
import me.tearsmilk.rainfy.action.MoreActions;
import me.tearsmilk.rainfy.api.EndReason;
import me.tearsmilk.rainfy.api.RainFyProvider;
import me.tearsmilk.rainfy.command.CoreCommands;
import me.tearsmilk.rainfy.command.RainCommand;
import me.tearsmilk.rainfy.core.Api;
import me.tearsmilk.rainfy.core.Dispatcher;
import me.tearsmilk.rainfy.core.DropEngine;
import me.tearsmilk.rainfy.core.DropListener;
import me.tearsmilk.rainfy.core.PlayerTracker;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.core.RainQueue;
import me.tearsmilk.rainfy.core.RainService;
import me.tearsmilk.rainfy.core.Rains;
import me.tearsmilk.rainfy.economy.EconomyService;
import me.tearsmilk.rainfy.shop.ShopModule;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.IdentityMoves;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Sched;
import me.tearsmilk.rainfy.zone.Zones;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** RainFy (fy-05) by tearsmilk. */
public final class RainFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private volatile Conf conf = Conf.EMPTY;
    private NamespacedKey umbrellaKey;
    private EconomyService economy;
    private Zones zones;
    private Rains rains;
    private ActionRegistry registry;
    private Actions actions;
    private Dispatcher dispatcher;
    private RainQueue queue;
    private DropEngine drops;
    private PlayerTracker tracker;
    private RainService service;
    private CoreCommands commands;
    private ShopModule shop;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        umbrellaKey = new NamespacedKey(this, "umbrella");
        economy = new EconomyService(getDataFolder(), getLogger());
        registry = new ActionRegistry();
        CoreActions.register(this, registry);
        CoreConditions.register(this, registry);
        MoreActions.register(this, registry);
        actions = new Actions(this, registry);
        dispatcher = new Dispatcher(this);
        zones = new Zones(this);
        rains = new Rains(this);
        queue = new RainQueue(this);
        drops = new DropEngine(this);
        tracker = new PlayerTracker(this);
        service = new RainService(this);
        shop = new ShopModule(this);
        loadFiles();

        Api api = new Api(this);
        IdentityMoves.start(this, (from, to) -> {
            shop.purchases().move(from, to);
            return CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "paid orders", queue.move(from, to)));
        });
        for (Listener l : new Listener[] {tracker, new DropListener(this), api}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        RainCommand executor = new RainCommand(this);
        commands = new CoreCommands(this);
        commands.register(executor);
        shop.commands(executor);
        PluginCommand command = getCommand("rain");
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        shop.enable();
        RainFyProvider.set(api);

        sched.globalTimer(service::tick, 1L);
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        sched.global(this::validate); // all plugins are enabled by then
        getLogger().info("RainFy " + getDescription().getVersion() + ": " + rains.all().size() + " rains"
                + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        RainFyProvider.set(null);
        if (service != null) {
            service.stopAll(EndReason.SHUTDOWN);
        }
        if (shop != null) {
            shop.disable();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    /** Main (global) thread. Running rains end first; paid ones go back to the queue. */
    public void reloadAll() {
        service.stopAll(EndReason.RELOAD);
        reloadConfig();
        economy.builtIn().reload();
        loadFiles();
        validate();
    }

    private void validate() {
        rains.validate(problem -> getLogger().warning(problem));
        FileConfiguration c = getConfig();
        place("config.yml default-zone", c.getString("default-zone", "global"));
        for (String zone : c.getStringList("shop.zones")) {
            place("config.yml shop.zones", zone);
        }
        for (String id : c.getStringList("schedule.rains")) {
            if (rains.get(id) == null) {
                getLogger().warning("config.yml schedule.rains: there is no rain '" + id + "'");
            }
        }
        if (!economy.known(c.getString("economy.provider"))) {
            getLogger().warning("config.yml economy.provider: unknown economy '" + c.getString("economy.provider") + "'");
        }
        for (Rain r : rains.all()) {
            for (String zone : r.zones) {
                place("rains/" + r.id + ".yml zones", zone);
            }
            if (!economy.known(r.currency)) {
                getLogger().warning("rains/" + r.id + ".yml: unknown currency '" + r.currency + "'");
            }
        }
    }

    /** Without a word in the log a rain with a mistyped region would just never come. */
    private void place(String where, String zone) {
        if (zones.resolve(zone) == null) {
            getLogger().warning(where + ": '" + zone + "' does not exist now, no rain falls there");
        }
    }

    private void loadFiles() {
        conf = Conf.of(getConfig(), text -> text);
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        messages = new Messages(texts("messages_", language), texts("rains_", language));
        Map<String, String> formats = new HashMap<>();
        for (String id : economy.ids()) { // one by one: a section cut out of the file still has its defaults
            formats.put(id, getConfig().getString("economy.format." + id));
        }
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D), formats);
        zones.load();
        File folder = new File(getDataFolder(), "rains");
        if (!folder.isDirectory()) { // only once: a deleted rain must not come back
            for (String name : bundled("rains/")) {
                saveResource(name, false);
            }
        }
        rains.load(folder);
        service.resetTimer();
        shop.load();
    }

    /** lang/prefix_language.yml with the bundled file (or the English one) behind it. */
    private YamlConfiguration texts(String prefix, String language) {
        for (String name : bundled("lang/")) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String file = "lang/" + prefix + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using ru_ru");
            file = "lang/" + prefix + "ru_ru.yml";
        }
        YamlConfiguration texts = readYaml(file);
        String bundled = getResource(file) != null ? file : "lang/" + prefix + "en_en.yml";
        try (InputStream in = getResource(bundled)) {
            texts.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + bundled + ": " + e.getMessage());
        }
        return texts;
    }

    /** Names of the .yml files in a folder of the jar. */
    private List<String> bundled(String folder) {
        List<String> out = new ArrayList<>();
        try (JarFile jar = new JarFile(getFile())) {
            for (Enumeration<JarEntry> e = jar.entries(); e.hasMoreElements();) {
                String name = e.nextElement().getName();
                if (name.startsWith(folder) && name.endsWith(".yml")) {
                    out.add(name);
                }
            }
        } catch (IOException e) {
            getLogger().warning("Could not read the plugin jar: " + e.getMessage());
        }
        return out;
    }

    /** Copy a bundled file to the plugin folder unless it is there. */
    public void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    public YamlConfiguration readYaml(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        File file = new File(getDataFolder(), name);
        if (!file.exists()) {
            return yaml;
        }
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error, the default settings are used until it is fixed: " + e.getMessage());
            InputStream in = getResource(name);
            if (in != null) {
                return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        }
        return yaml;
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    /** config.yml as plain maps. */
    public Conf conf() {
        return conf;
    }

    public NamespacedKey umbrellaKey() {
        return umbrellaKey;
    }

    public EconomyService economy() {
        return economy;
    }

    public Zones zones() {
        return zones;
    }

    public Rains rains() {
        return rains;
    }

    public ActionRegistry registry() {
        return registry;
    }

    public Actions actions() {
        return actions;
    }

    public Dispatcher dispatcher() {
        return dispatcher;
    }

    public RainQueue queue() {
        return queue;
    }

    public DropEngine drops() {
        return drops;
    }

    public PlayerTracker tracker() {
        return tracker;
    }

    public RainService service() {
        return service;
    }

    public CoreCommands commands() {
        return commands;
    }

    public ShopModule shop() {
        return shop;
    }
}
