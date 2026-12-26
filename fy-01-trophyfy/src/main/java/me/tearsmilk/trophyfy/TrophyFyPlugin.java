package me.tearsmilk.trophyfy;

import me.tearsmilk.trophyfy.combat.CombatTagService;
import me.tearsmilk.trophyfy.commands.TrophyCommand;
import me.tearsmilk.trophyfy.commands.TrophyTabCompleter;
import me.tearsmilk.trophyfy.config.Messages;
import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.economy.EconomyService;
import me.tearsmilk.trophyfy.hunt.EligibilityService;
import me.tearsmilk.trophyfy.hunt.HuntManager;
import me.tearsmilk.trophyfy.listeners.CombatListener;
import me.tearsmilk.trophyfy.listeners.PlayerConnectionListener;
import me.tearsmilk.trophyfy.listeners.TrophyItemListener;
import me.tearsmilk.trophyfy.region.RegionService;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import me.tearsmilk.trophyfy.scheduler.Schedulers;
import me.tearsmilk.trophyfy.stats.StatsManager;
import me.tearsmilk.trophyfy.trophy.TrophyItemFactory;
import me.tearsmilk.trophyfy.util.GlyphService;
import me.tearsmilk.trophyfy.util.IdentityMoves;
import me.tearsmilk.trophyfy.util.Notify;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.concurrent.CompletableFuture;

/** TrophyFy (fy-01) — free trophy-hunt plugin by tearsmilk. */
public final class TrophyFyPlugin extends JavaPlugin {

    private SchedulerAdapter scheduler;
    private GlyphService glyphs;
    private Messages messages;
    private TrophyConfig config;
    private StatsManager stats;
    private EconomyService economy;
    private EligibilityService eligibility;
    private TrophyItemFactory trophyItems;
    private RegionService region;
    private CombatTagService combat;
    private HuntManager hunt;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = new TrophyConfig(getConfig());
        this.scheduler = Schedulers.create(this);
        this.glyphs = new GlyphService(getLogger());
        this.messages = loadMessages();

        Notify notify = new Notify(scheduler);
        this.stats = new StatsManager(getDataFolder(), getLogger());
        this.economy = new EconomyService(config, scheduler, getDataFolder(), getLogger());
        this.trophyItems = new TrophyItemFactory(this, config);
        this.region = new RegionService(getLogger(), config);
        this.combat = new CombatTagService(config);
        this.eligibility = new EligibilityService(config,
                uuid -> hunt != null && hunt.isBearer(uuid), region);
        this.hunt = new HuntManager(this, scheduler, notify, economy, stats, eligibility,
                trophyItems, region, config, messages);

        PluginCommand cmd = getCommand("trophyfy");
        if (cmd != null) {
            cmd.setExecutor(new TrophyCommand(this));
            cmd.setTabCompleter(new TrophyTabCompleter());
        }

        IdentityMoves.start(this, (from, to) -> {
            eligibility.move(from, to);
            return CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "statistics", stats.move(from, to)));
        });
        getServer().getPluginManager().registerEvents(new CombatListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerConnectionListener(this, scheduler), this);
        getServer().getPluginManager().registerEvents(new TrophyItemListener(this), this);

        long saveTicks = config.saveIntervalSeconds * 20L;
        scheduler.runGlobalTimer(this::saveData, saveTicks, saveTicks);

        scheduler.runGlobalTimer(() -> economy.builtIn().save(), 200L, 200L);
        scheduler.runGlobalLater(economy::refresh, 1L); // an economy plugin may be enabled after this one
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) { // enabled on a running server
            scheduler.runAtEntity(p, () -> hunt.cleanUp(p));
        }

        if (config.autoStart) {
            scheduler.runGlobalLater(hunt::tryAutoStart, 40L);
        }

        getLogger().info("TrophyFy " + getDescription().getVersion() + " enabled"
                + (scheduler.isFolia() ? " (Folia mode)" : "")
                + (glyphs.hasProvider() ? " with glyph support" : "") + ".");
    }

    @Override
    public void onDisable() {
        if (hunt != null) {
            hunt.shutdownClearVisuals();
        }
        saveData();
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    private void saveData() {
        if (stats != null) {
            stats.save();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    /** Reload config + messages (reward/economy-provider changes need a restart). */
    public void reloadAll() {
        reloadConfig();
        this.config = new TrophyConfig(getConfig());
        this.messages = loadMessages();
        this.combat.updateConfig(config);
        this.hunt.applyReload(config, messages);
        this.economy.builtIn().reload();
    }

    /**
     * Load the message file for the configured language (settings.language),
     * e.g. messages_ru_ru.yml. Bundled: ru_ru, en_en. Falls back to ru_ru when
     * the requested file is missing.
     */
    private Messages loadMessages() {
        saveResourceIfMissing("messages_ru_ru.yml");
        saveResourceIfMissing("messages_en_en.yml");

        String lang = config.language;
        File file = new File(getDataFolder(), "messages_" + lang + ".yml");
        if (!file.exists()) {
            try {
                saveResource("messages_" + lang + ".yml", false); // bundled extra language?
            } catch (IllegalArgumentException ignored) {
                // not a bundled language and no user file present
            }
        }
        if (!file.exists()) {
            getLogger().warning("Language file messages_" + lang + ".yml not found; using ru_ru.");
            file = new File(getDataFolder(), "messages_ru_ru.yml");
        } else {
            getLogger().info("Language: " + lang);
        }
        java.io.InputStream in = getResource(file.getName());
        Messages loaded = new Messages(file, org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                new java.io.InputStreamReader(in != null ? in : getResource("messages_en_en.yml"), java.nio.charset.StandardCharsets.UTF_8)));
        loaded.setGlyphs(glyphs);
        return loaded;
    }

    private void saveResourceIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    // ---- accessors for the command layer ----

    public Messages messages() {
        return messages;
    }

    public TrophyConfig config() {
        return config;
    }

    public HuntManager hunt() {
        return hunt;
    }

    public CombatTagService combat() {
        return combat;
    }

    public EconomyService economy() {
        return economy;
    }

    public StatsManager stats() {
        return stats;
    }
}
