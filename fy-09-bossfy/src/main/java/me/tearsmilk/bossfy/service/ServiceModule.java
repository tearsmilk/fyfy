package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightObserver;
import me.tearsmilk.bossfy.fight.FightResult;
import me.tearsmilk.bossfy.gui.Icons;
import me.tearsmilk.bossfy.gui.MenuListener;
import me.tearsmilk.bossfy.gui.Menus;
import me.tearsmilk.bossfy.hook.PapiExpansion;
import me.tearsmilk.bossfy.module.Module;
import me.tearsmilk.bossfy.util.IdentityMoves;
import me.tearsmilk.bossfy.util.OwnedYaml;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;


/**
 * Everything around the fights: rewards and their storage, cores, altars and NPCs, menus, statistics,
 * placeholders, exports. The base calls the methods below and knows nothing else about them.
 */
public final class ServiceModule implements Module, FightObserver {

    private final BossFyPlugin plugin;
    private final Claims claims;
    private final SavedItems saved;
    private final Cores cores;
    private final Shop shop;
    private final Rewards rewards;
    private final Stats stats;
    private final Places places;
    private final Icons icons;
    private final MenuListener menuListener;
    private final Menus menus;
    private final MenuExporter exporter;
    private boolean started;

    public ServiceModule(BossFyPlugin plugin) {
        this.plugin = plugin;
        claims = new Claims(plugin);
        saved = new SavedItems(new OwnedYaml(new File(plugin.getDataFolder(), "items.yml"), plugin.getLogger(), plugin::io, null));
        cores = new Cores(plugin, claims);
        shop = new Shop(plugin, claims, cores);
        rewards = new Rewards(plugin, claims, cores, shop, saved);
        stats = new Stats(plugin);
        places = new Places(plugin);
        icons = new Icons(plugin);
        menuListener = new MenuListener(plugin);
        menus = new Menus(plugin, this, icons, menuListener);
        exporter = new MenuExporter(plugin, this, icons);
    }

    /** The player has a new id. Done when all of it is on the disk. */
    private CompletableFuture<String> move(UUID from, UUID to) {
        CompletableFuture<String> done = new CompletableFuture<>();
        plugin.io(() -> {
            try {
                String moved = IdentityMoves.what("rewards", claims.move(from, to), "money", plugin.economy().builtIn().move(from, to),
                        "statistics", stats.move(from, to));
                Player here = moved.isEmpty() ? null : Bukkit.getPlayer(to);
                if (here != null) { // his join was faster than this thread
                    plugin.sched().entity(here, () -> claims.tidy(here));
                }
                plugin.io(() -> done.complete(moved)); // behind the file of the statistics
            } catch (IOException | RuntimeException e) {
                done.completeExceptionally(e);
            }
        });
        return done;
    }

    @Override
    public void enable() {
        claims.load();
        stats.load();
        IdentityMoves.start(plugin, this::move);
        places.load();
        PlaceListener clicks = new PlaceListener(plugin, this);
        for (Listener l : new Listener[] {claims, menuListener, clicks}) {
            Bukkit.getPluginManager().registerEvents(l, plugin);
        }
        if (Bukkit.getPluginManager().isPluginEnabled("Citizens") && !clicks.citizens()) {
            plugin.getLogger().warning("This version of Citizens is not supported, its NPCs cannot take cores.");
        }
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(plugin, this).register();
        }
        ServiceCommands.register(plugin, this);
        plugin.fights().observe(this);
        started = true;
        // economies of other plugins may appear a little later than this one
        plugin.sched().globalLater(claims::settle, 40);
        plugin.sched().globalTimer(claims::settle, 20 * 60);
        plugin.sched().globalTimer(claims::compact, 20 * 60 * 5);
        plugin.sched().globalTimer(places::tick, 40);
        for (Player p : Bukkit.getOnlinePlayers()) { // after /reload of the server
            plugin.sched().entity(p, () -> claims.welcome(p));
        }
    }

    @Override
    public void reload(Problems problems) {
        plugin.saveMissing("menus.yml");
        icons.load(plugin.read("menus.yml"));
        saved.load();
        cores.reload(problems);
        rewards.reload(problems);
        menuListener.closeAll(false);
    }

    @Override
    public void ended(Fight fight, FightResult result) {
        rewards.ended(fight, result);
        stats.add(result, rewards.minimum());
    }

    @Override
    public void disable() {
        if (started) {
            menuListener.closeAll(true);
            places.disable();
            saved.flush();
        }
    }

    public Claims claims() {
        return claims;
    }

    public SavedItems saved() {
        return saved;
    }

    public Cores cores() {
        return cores;
    }

    public Shop shop() {
        return shop;
    }

    public Rewards rewards() {
        return rewards;
    }

    public Stats stats() {
        return stats;
    }

    public Places places() {
        return places;
    }

    public Menus menus() {
        return menus;
    }

    MenuExporter exporter() {
        return exporter;
    }
}
