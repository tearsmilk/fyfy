package me.tearsmilk.chestfy;

import me.tearsmilk.chestfy.chest.ChestListener;
import me.tearsmilk.chestfy.chest.ChestLooks;
import me.tearsmilk.chestfy.chest.ChestMenu;
import me.tearsmilk.chestfy.chest.DeathDrop;
import me.tearsmilk.chestfy.chest.ItemRules;
import me.tearsmilk.chestfy.chest.Organizer;
import me.tearsmilk.chestfy.chest.Sessions;
import me.tearsmilk.chestfy.chest.Settings;
import me.tearsmilk.chestfy.chest.SlotService;
import me.tearsmilk.chestfy.command.Aliases;
import me.tearsmilk.chestfy.command.ChestCommand;
import me.tearsmilk.chestfy.economy.EconomyService;
import me.tearsmilk.chestfy.gui.Icons;
import me.tearsmilk.chestfy.gui.MenuListener;
import me.tearsmilk.chestfy.hook.PapiExpansion;
import me.tearsmilk.chestfy.shop.Purchases;
import me.tearsmilk.chestfy.storage.StorageManager;
import me.tearsmilk.chestfy.storage.VanillaImport;
import me.tearsmilk.chestfy.util.IdentityMoves;
import me.tearsmilk.chestfy.util.Messages;
import me.tearsmilk.chestfy.util.Sched;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionException;

/** ChestFy (fy-06) by tearsmilk. */
public final class ChestFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private volatile Settings settings;
    private EconomyService economy;
    private StorageManager storages;
    private VanillaImport vanillaImport;
    private SlotService slots;
    private ItemRules rules;
    private Sessions sessions;
    private Icons icons;
    private ChestLooks looks;
    private ChestMenu chestMenu;
    private MenuListener menuListener;
    private Purchases purchases;
    private Aliases aliases;
    /** config.yml could not be read at the start, the bundled values are used instead. */
    private boolean configBroken;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        configBroken = !readable("config.yml");
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        storages = new StorageManager(getDataFolder(), getLogger());
        storages.onDisk(storage -> economy.builtIn().settle(storage.owner(), storage.payment()), economy.builtIn()::save);
        vanillaImport = new VanillaImport(this);
        slots = new SlotService(this);
        rules = new ItemRules(this);
        sessions = new Sessions(this);
        icons = new Icons(this);
        looks = new ChestLooks(this, icons);
        chestMenu = new ChestMenu(this, looks);
        menuListener = new MenuListener(this);
        purchases = new Purchases(this);
        PluginCommand command = getCommand("cfy");
        ChestCommand executor = new ChestCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        aliases = new Aliases(this, command);
        loadFiles();

        Organizer organizer = new Organizer(this);
        chestMenu.action("sort", (player, session, click) -> organizer.sort(session));
        chestMenu.action("search", (player, session, click) -> organizer.clickSearch(player, session));
        chestMenu.lockedAction(purchases::clickLocked);
        chestMenu.action("buy", purchases::clickButton);

        IdentityMoves.start(this, (from, to) -> storages.move(from, to).handle((moved, error) -> {
            boolean money = economy.builtIn().move(from, to); // after the chest: its open payments may bring money back
            if (error != null) {
                throw new CompletionException("the ender chest stays" + (money ? ", the money has moved" : ""), error);
            }
            return IdentityMoves.what("ender chest", moved, "money", money);
        }));
        getServer().getPluginManager().registerEvents(new ChestListener(this), this);
        getServer().getPluginManager().registerEvents(new DeathDrop(this), this);
        getServer().getPluginManager().registerEvents(menuListener, this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(this).register();
        }
        sched.globalLater(aliases::apply, 1L); // after every other plugin has its commands
        scheduleSaves();
        sched.globalTimer(slots::checkPermissions, 20L);
        sched.globalTimer(() -> {
            economy.builtIn().save();
            storages.retry();
        }, 20L * 60);
        for (Player player : getServer().getOnlinePlayers()) { // loaded into a running server
            sched.entity(player, () -> sessions.join(player));
        }
        getLogger().info("ChestFy " + getDescription().getVersion() + (sched.isFolia() ? ", Folia mode" : ""));
    }

    /** Re-arms itself, so that a new interval from the config is used after a reload. */
    private void scheduleSaves() {
        sched.globalLater(() -> {
            sessions.saveOpen();
            scheduleSaves();
        }, settings.saveSeconds * 20L);
    }

    @Override
    public void onDisable() {
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (sessions != null) {
            sessions.shutdown();
        }
        if (storages != null) {
            storages.shutdown();
        }
        if (aliases != null) {
            aliases.remove();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    /**
     * Read all files again. Storages stay in memory, open menus are closed and saved. With a typo in
     * one of the files nothing changes at all: other prices or fewer slots would be worse than old settings.
     *
     * @return the files with an error
     */
    public List<String> reloadAll() {
        economy.builtIn().reload();
        saveDefaultConfig();
        List<String> broken = new ArrayList<>();
        String[] files = getDataFolder().list((folder, name) -> name.matches("config\\.yml|menus\\.yml|messages_.*\\.yml"));
        for (String name : files == null ? new String[0] : files) {
            if (!readable(name)) {
                broken.add(name);
            }
        }
        if (!broken.isEmpty()) {
            return broken;
        }
        configBroken = false;
        reloadConfig();
        menuListener.closeAll(false);
        sessions.closeAll();
        loadFiles();
        sched.global(aliases::apply);
        return broken;
    }

    /** False when the file is there but has an error; the console hears which one. */
    private boolean readable(String name) {
        File file = new File(getDataFolder(), name);
        try {
            if (file.exists()) {
                new YamlConfiguration().load(file);
            }
            return true;
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error: " + e.getMessage());
            return false;
        }
    }

    private void loadFiles() {
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml", "menus.yml"}) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
        }
        YamlConfiguration texts = read(file);
        texts.setDefaults(bundled(getResource(file) != null ? file : "messages_en_en.yml"));
        messages = new Messages(texts);
        settings = new Settings(getConfig());
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D));
        YamlConfiguration menus = read("menus.yml");
        icons.load(menus);
        looks.load(menus);
        rules.load();
        purchases.load();
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    private YamlConfiguration read(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(getDataFolder(), name));
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error and was not loaded: " + e.getMessage());
            return bundled(name);
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration()
                    : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    public boolean configBroken() {
        return configBroken;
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

    public StorageManager storages() {
        return storages;
    }

    public VanillaImport vanillaImport() {
        return vanillaImport;
    }

    public SlotService slots() {
        return slots;
    }

    public ItemRules rules() {
        return rules;
    }

    public Sessions sessions() {
        return sessions;
    }

    public Icons icons() {
        return icons;
    }

    public ChestMenu chestMenu() {
        return chestMenu;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public Purchases purchases() {
        return purchases;
    }
}
