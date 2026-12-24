package me.tearsmilk.totemsfy;

import me.tearsmilk.totemsfy.command.TotemsCommand;
import me.tearsmilk.totemsfy.economy.EconomyService;
import me.tearsmilk.totemsfy.hook.PackExporter;
import me.tearsmilk.totemsfy.hook.PapiExpansion;
import me.tearsmilk.totemsfy.listener.RescueListener;
import me.tearsmilk.totemsfy.listener.RewardListener;
import me.tearsmilk.totemsfy.shop.MenuExporter;
import me.tearsmilk.totemsfy.shop.Purchases;
import me.tearsmilk.totemsfy.shop.ShopGui;
import me.tearsmilk.totemsfy.totem.Abilities;
import me.tearsmilk.totemsfy.totem.Combat;
import me.tearsmilk.totemsfy.totem.Statuses;
import me.tearsmilk.totemsfy.totem.Summons;
import me.tearsmilk.totemsfy.totem.TotemItems;
import me.tearsmilk.totemsfy.totem.TotemRegistry;
import me.tearsmilk.totemsfy.totem.TotemService;
import me.tearsmilk.totemsfy.totem.Tracker;
import me.tearsmilk.totemsfy.util.IdentityMoves;
import me.tearsmilk.totemsfy.util.Messages;
import me.tearsmilk.totemsfy.util.Sched;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** TotemsFy (fy-02) by tearsmilk. */
public final class TotemsFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private Purchases purchases;
    private Abilities abilities;
    private Combat combat;
    private Statuses statuses;
    private Summons summons;
    private Tracker tracker;
    private TotemItems items;
    private TotemRegistry totems;
    private TotemService service;
    private ShopGui shop;
    private MenuExporter exporter;
    private PackExporter packs;
    private boolean placeholders;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        purchases = new Purchases(this);
        combat = new Combat(this);
        statuses = new Statuses(this);
        summons = new Summons(this);
        tracker = new Tracker();
        abilities = new Abilities(this);
        items = new TotemItems(this);
        totems = new TotemRegistry(this);
        service = new TotemService(this);
        shop = new ShopGui(this);
        exporter = new MenuExporter(this);
        packs = new PackExporter(this, getFile());
        loadFiles();

        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "cooldowns", service.move(from, to))));
        for (Listener l : new Listener[] {combat, statuses, summons, tracker, shop, new RescueListener(this), new RewardListener(this)}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        PluginCommand command = getCommand("totems");
        TotemsCommand executor = new TotemsCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            placeholders = new PapiExpansion(this).register();
        }
        sched.globalTimer(() -> economy.builtIn().save(), 20L * 60);
        getLogger().info("TotemsFy " + getDescription().getVersion() + ": " + totems.all().size() + " totems"
                + (sched.isFolia() ? ", Folia mode" : "") + (placeholders ? ", PlaceholderAPI" : ""));
    }

    @Override
    public void onDisable() {
        if (shop != null) {
            shop.closeAll();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    public void reloadAll() {
        reloadConfig();
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
            sched.entity(p, () -> shop.closeIfOpen(p));
        }
        economy.builtIn().reload();
        loadFiles();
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
        saveMissing("totems.yml");
        totems.load(read("totems.yml"));
        saveMissing("shop.yml");
        shop.load(read("shop.yml"));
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

    public Abilities abilities() {
        return abilities;
    }

    public Combat combat() {
        return combat;
    }

    public Statuses statuses() {
        return statuses;
    }

    public Summons summons() {
        return summons;
    }

    public Tracker tracker() {
        return tracker;
    }

    public TotemItems items() {
        return items;
    }

    public TotemRegistry totems() {
        return totems;
    }

    public TotemService service() {
        return service;
    }

    public ShopGui shop() {
        return shop;
    }

    public MenuExporter exporter() {
        return exporter;
    }

    public PackExporter packs() {
        return packs;
    }

    public boolean placeholders() {
        return placeholders;
    }
}
