package me.tearsmilk.trophyfy;

import me.tearsmilk.trophyfy.commands.TrophyCommand;
import me.tearsmilk.trophyfy.commands.TrophyTabCompleter;
import me.tearsmilk.trophyfy.config.Messages;
import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.economy.EconomyService;
import me.tearsmilk.trophyfy.hunt.EligibilityService;
import me.tearsmilk.trophyfy.hunt.HuntManager;
import me.tearsmilk.trophyfy.listeners.CombatListener;
import me.tearsmilk.trophyfy.listeners.PlayerConnectionListener;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import me.tearsmilk.trophyfy.scheduler.Schedulers;
import me.tearsmilk.trophyfy.stats.StatsManager;
import me.tearsmilk.trophyfy.util.GlyphService;
import me.tearsmilk.trophyfy.util.Notify;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/** TrophyFy (fy-01) — free trophy-hunt plugin by tearsmilk. */
public final class TrophyFyPlugin extends JavaPlugin {

    private SchedulerAdapter scheduler;
    private GlyphService glyphs;
    private Messages messages;
    private TrophyConfig config;
    private StatsManager stats;
    private EconomyService economy;
    private EligibilityService eligibility;
    private HuntManager hunt;

    private File messagesFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }

        this.config = new TrophyConfig(getConfig());
        this.scheduler = Schedulers.create(this);
        this.glyphs = new GlyphService(getLogger());

        this.messages = new Messages(messagesFile);
        this.messages.setGlyphs(glyphs);

        Notify notify = new Notify(scheduler);
        this.stats = new StatsManager(getDataFolder(), getLogger());
        this.economy = new EconomyService(config, scheduler, getDataFolder(), getLogger());
        this.eligibility = new EligibilityService(config,
                uuid -> hunt != null && hunt.isBearer(uuid));
        this.hunt = new HuntManager(this, scheduler, notify, economy, stats, eligibility, config, messages);

        PluginCommand cmd = getCommand("trophyfy");
        if (cmd != null) {
            cmd.setExecutor(new TrophyCommand(this));
            cmd.setTabCompleter(new TrophyTabCompleter());
        }

        getServer().getPluginManager().registerEvents(new CombatListener(hunt), this);
        getServer().getPluginManager().registerEvents(new PlayerConnectionListener(hunt, scheduler), this);

        long saveTicks = config.saveIntervalSeconds * 20L;
        scheduler.runGlobalTimer(this::saveData, saveTicks, saveTicks);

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
        this.messages.load(messagesFile);
        this.messages.setGlyphs(glyphs);
        this.hunt.applyReload(config, messages);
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

    public EconomyService economy() {
        return economy;
    }

    public StatsManager stats() {
        return stats;
    }
}
