package me.tearsmilk.meteorfy;

import me.tearsmilk.meteorfy.command.MeteorCommand;
import me.tearsmilk.meteorfy.economy.EconomyService;
import me.tearsmilk.meteorfy.hook.PapiExpansion;
import me.tearsmilk.meteorfy.hook.WorldGuardHook;
import me.tearsmilk.meteorfy.listener.ProtectionListener;
import me.tearsmilk.meteorfy.meteor.ChunkLoader;
import me.tearsmilk.meteorfy.meteor.CraterStore;
import me.tearsmilk.meteorfy.meteor.Drops;
import me.tearsmilk.meteorfy.meteor.Effects;
import me.tearsmilk.meteorfy.meteor.Guide;
import me.tearsmilk.meteorfy.meteor.Hologram;
import me.tearsmilk.meteorfy.meteor.MeteorService;
import me.tearsmilk.meteorfy.meteor.Points;
import me.tearsmilk.meteorfy.meteor.Queue;
import me.tearsmilk.meteorfy.meteor.SiteFinder;
import me.tearsmilk.meteorfy.meteor.Terrain;
import me.tearsmilk.meteorfy.meteor.TypeRegistry;
import me.tearsmilk.meteorfy.meteor.TypesUpgrade;
import me.tearsmilk.meteorfy.shop.DropsGui;
import me.tearsmilk.meteorfy.shop.MenuExporter;
import me.tearsmilk.meteorfy.shop.Purchases;
import me.tearsmilk.meteorfy.shop.ShopGui;
import me.tearsmilk.meteorfy.util.IdentityMoves;
import me.tearsmilk.meteorfy.util.Messages;
import me.tearsmilk.meteorfy.util.SafeFile;
import me.tearsmilk.meteorfy.util.Sched;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** MeteorFy (fy-04) by tearsmilk. */
public final class MeteorFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private Purchases purchases;
    private TypeRegistry types;
    private volatile Terrain terrain;
    private Points points;
    private Queue queue;
    private ChunkLoader chunks;
    private CraterStore craters;
    private SiteFinder finder;
    private WorldGuardHook worldGuard;
    private Effects effects;
    private Hologram hologram;
    private Guide guide;
    private MeteorService meteors;
    private ShopGui shop;
    private MenuExporter exporter;
    private Drops drops;
    private DropsGui dropsGui;
    private boolean placeholders;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        purchases = new Purchases(this);
        types = new TypeRegistry(this);
        points = new Points(getDataFolder(), getLogger());
        queue = new Queue(this);
        chunks = new ChunkLoader(this, sched);
        craters = new CraterStore(this);
        finder = new SiteFinder(this);
        worldGuard = new WorldGuardHook(getLogger());
        effects = new Effects(this);
        hologram = new Hologram(this);
        guide = new Guide(this);
        meteors = new MeteorService(this);
        shop = new ShopGui(this);
        exporter = new MenuExporter(this);
        drops = new Drops(getDataFolder(), getLogger());
        dropsGui = new DropsGui(this);
        loadFiles();
        meteors.schedule();

        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "paid orders", queue.move(from, to))));
        for (Listener l : new Listener[] {craters, effects, hologram, guide, shop, dropsGui, new ProtectionListener(this)}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        PluginCommand command = getCommand("meteor");
        MeteorCommand executor = new MeteorCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            placeholders = new PapiExpansion(this).register();
        }
        craters.start();
        sched.globalTimer(meteors::tick, 20L);
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        getLogger().info("MeteorFy " + getDescription().getVersion() + ": " + types.all().size() + " types"
                + (sched.isFolia() ? ", Folia mode" : "") + (placeholders ? ", PlaceholderAPI" : "")
                + (worldGuard.available() ? ", WorldGuard" : ""));
    }

    @Override
    public void onDisable() {
        if (shop != null) {
            shop.closeAll();
            dropsGui.closeAll();
        }
        if (meteors != null) {
            meteors.disable();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
        if (sched != null) {
            sched.close();
        }
    }

    /** The current meteorite keeps the settings of its type; everything else changes at once. */
    public void reloadAll() {
        reloadConfig();
        for (Player p : getServer().getOnlinePlayers()) {
            sched.entity(p, () -> {
                shop.closeIfOpen(p);
                dropsGui.closeIfOpen(p);
            });
        }
        economy.builtIn().reload();
        loadFiles();
        meteors.schedule();
    }

    private void loadFiles() {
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
        saveMissing("types.yml");
        upgradeTypes();
        types.load(read("types.yml"), language);
        drops.load();
        terrain = new Terrain(getConfig().getConfigurationSection("landing"));
        points.load();
        saveMissing("shop.yml");
        shop.load(read("shop.yml"));
        for (String world : getConfig().getConfigurationSection("landing.worlds") == null ? new String[0]
                : getConfig().getConfigurationSection("landing.worlds").getKeys(false).toArray(new String[0])) {
            if (Bukkit.getWorld(world) == null) {
                getLogger().warning("config.yml, landing.worlds: the world '" + world + "' is not loaded");
            }
        }
    }

    /** Earlier releases had smaller meteorites, the first one also no shapes. The old file is kept next to the new one. */
    private void upgradeTypes() {
        File file = new File(getDataFolder(), "types.yml");
        try (InputStream in = getResource("types.yml")) {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            YamlConfiguration old = new YamlConfiguration();
            old.loadFromString(text);
            if (old.getInt("version", 1) >= TypesUpgrade.VERSION || old.getConfigurationSection("types") == null) {
                return;
            }
            String now = TypesUpgrade.upgrade(text, old.getInt("version", 1), YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)).getConfigurationSection("types"));
            YamlConfiguration check = new YamlConfiguration();
            check.loadFromString(now);
            if (check.getInt("version") != TypesUpgrade.VERSION) {
                return;
            }
            String kept = old.getInt("version", 1) < 2 ? "types-old.yml" : "types-old-" + old.getInt("version") + ".yml";
            Files.copy(file.toPath(), new File(getDataFolder(), kept).toPath(), StandardCopyOption.REPLACE_EXISTING);
            SafeFile.write(file, now);
            getLogger().info("types.yml now has the new shapes and sizes, your own changes are kept. The old file is " + kept);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning("types.yml was not brought up to date: " + e.getMessage());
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

    public EconomyService economy() {
        return economy;
    }

    public Purchases purchases() {
        return purchases;
    }

    public TypeRegistry types() {
        return types;
    }

    public Drops drops() {
        return drops;
    }

    public DropsGui dropsGui() {
        return dropsGui;
    }

    public Terrain terrain() {
        return terrain;
    }

    public Points points() {
        return points;
    }

    public Queue queue() {
        return queue;
    }

    public ChunkLoader chunks() {
        return chunks;
    }

    public CraterStore craters() {
        return craters;
    }

    public SiteFinder finder() {
        return finder;
    }

    public WorldGuardHook worldGuard() {
        return worldGuard;
    }

    public Effects effects() {
        return effects;
    }

    public Hologram hologram() {
        return hologram;
    }

    public Guide guide() {
        return guide;
    }

    public MeteorService meteors() {
        return meteors;
    }

    public ShopGui shop() {
        return shop;
    }

    public MenuExporter exporter() {
        return exporter;
    }

    public boolean placeholders() {
        return placeholders;
    }
}
