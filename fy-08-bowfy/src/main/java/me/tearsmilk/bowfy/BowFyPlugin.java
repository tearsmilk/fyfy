package me.tearsmilk.bowfy;

import me.tearsmilk.bowfy.api.BowFyApi;
import me.tearsmilk.bowfy.bow.BowItems;
import me.tearsmilk.bowfy.bow.BowRegistry;
import me.tearsmilk.bowfy.command.BowCommand;
import me.tearsmilk.bowfy.economy.EconomyService;
import me.tearsmilk.bowfy.gui.MenuListener;
import me.tearsmilk.bowfy.gui.Menus;
import me.tearsmilk.bowfy.hook.PapiExpansion;
import me.tearsmilk.bowfy.listener.BowListener;
import me.tearsmilk.bowfy.listener.RewardListener;
import me.tearsmilk.bowfy.mode.ModeRegistry;
import me.tearsmilk.bowfy.shop.MenuExporter;
import me.tearsmilk.bowfy.shop.Purchases;
import me.tearsmilk.bowfy.shot.Combat;
import me.tearsmilk.bowfy.shot.Effects;
import me.tearsmilk.bowfy.shot.Shooter;
import me.tearsmilk.bowfy.shot.ShotManager;
import me.tearsmilk.bowfy.util.IdentityMoves;
import me.tearsmilk.bowfy.util.Messages;
import me.tearsmilk.bowfy.util.Sched;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** BowFy (fy-08) by tearsmilk. */
public final class BowFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private ModeRegistry modes;
    private BowRegistry bows;
    private BowItems items;
    private Combat combat;
    private Effects effects;
    private ShotManager shots;
    private Shooter shooter;
    private BowListener bowListener;
    private Purchases purchases;
    private MenuExporter exporter;
    private Menus menus;
    private MenuListener menuListener;
    private boolean placeholders;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        combat = new Combat(this);
        effects = new Effects(this);
        shots = new ShotManager(this);
        shooter = new Shooter(this);
        modes = new ModeRegistry(this);
        bows = new BowRegistry(this);
        items = new BowItems(this);
        purchases = new Purchases(this);
        exporter = new MenuExporter(this);
        menus = new Menus(this);
        menuListener = new MenuListener(this);
        bowListener = new BowListener(this);
        loadFiles();

        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "cooldowns", shooter.move(from, to))));
        for (Listener l : new Listener[] {combat, shots, shooter, bowListener, menuListener, new RewardListener(this)}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        PluginCommand command = getCommand("bow");
        BowCommand executor = new BowCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            placeholders = new PapiExpansion(this).register();
        }
        BowFyApi.set(new BowFyApi(this));
        sched.global(() -> modes.validate()); // the first tick: other plugins have registered their blocks
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        sched.globalTimer(() -> {
            for (Player p : getServer().getOnlinePlayers()) {
                sched.entity(p, () -> bowListener.show(p));
            }
        }, 10L);
        getLogger().info("BowFy " + getDescription().getVersion() + ": " + bows.all().size() + " bows, " + modes.all().size() + " modes"
                + (sched.isFolia() ? ", Folia mode" : "") + (placeholders ? ", PlaceholderAPI" : ""));
    }

    @Override
    public void onDisable() {
        BowFyApi.set(null);
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (shots != null) {
            shots.disposeAll();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    public void reloadAll() {
        reloadConfig();
        economy.builtIn().reload();
        menuListener.closeAll(false);
        shots.stopAll(); // projectiles of the old settings end on their next tick
        loadFiles();
        modes.validate();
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
        for (String name : new String[] {"modes.yml", "bows.yml", "menus.yml"}) {
            saveMissing(name);
        }
        modes.load(read("modes.yml"));
        bows.load(read("bows.yml"));
        menus.load(read("menus.yml"));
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

    /** The hand with a BowFy bow, the main one first; null when there is none. */
    public EquipmentSlot bowHand(Player player) {
        return items.read(player.getInventory().getItemInMainHand()) != null ? EquipmentSlot.HAND
                : items.read(player.getInventory().getItemInOffHand()) != null ? EquipmentSlot.OFF_HAND : null;
    }

    public ItemStack held(Player player, EquipmentSlot hand) {
        return Shooter.held(player, hand);
    }

    public void hold(Player player, EquipmentSlot hand, ItemStack item) {
        Shooter.hold(player, hand, item);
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

    public ModeRegistry modes() {
        return modes;
    }

    public BowRegistry bows() {
        return bows;
    }

    public BowItems items() {
        return items;
    }

    public Combat combat() {
        return combat;
    }

    public Effects effects() {
        return effects;
    }

    public ShotManager shots() {
        return shots;
    }

    public Shooter shooter() {
        return shooter;
    }

    public BowListener bowListener() {
        return bowListener;
    }

    public Purchases purchases() {
        return purchases;
    }

    public MenuExporter exporter() {
        return exporter;
    }

    public Menus menus() {
        return menus;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public boolean placeholders() {
        return placeholders;
    }
}
