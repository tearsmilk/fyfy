package me.tearsmilk.startyfy.service;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.module.Module;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/** Keeps the server closed when a module that checks people could not start, and announces players when they are ready. */
public final class Gate implements Listener {

    private final StartyFyPlugin plugin;
    private volatile String broken;
    private volatile long told;

    public Gate(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** The start failed: closed until it works. */
    public void broken(Throwable e) {
        broken = Brand.NAME + " did not start (" + e + ")";
        plugin.getLogger().severe("The server is closed for players: " + broken);
    }

    /** null = open, else the reason for the console. No player gets in while it is not known who checks him. */
    private String closed() {
        if (broken != null) {
            return broken;
        }
        if (plugin.modules() == null || !plugin.modules().settled()) {
            return "the plugins are still starting";
        }
        for (String id : new String[] {"auth", "premium"}) {
            Module m = plugin.modules().get(id);
            if (m == null || m.state() == Module.State.FAILED) {
                return "the module " + id + " did not start (" + (m == null ? "missing" : m.why()) + ")";
            }
            if (m.state() == Module.State.ASIDE && !Bukkit.getPluginManager().isPluginEnabled(m.why())) {
                return m.why() + " does the login here and is switched off";
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String why;
        try {
            why = closed();
        } catch (RuntimeException | LinkageError e) {
            why = String.valueOf(e);
        }
        if (why == null) {
            return;
        }
        String text;
        try {
            text = plugin.messages().get("gate.closed");
        } catch (RuntimeException | LinkageError e) {
            text = "The server is closed for now. / \u0421\u0435\u0440\u0432\u0435\u0440 \u043f\u043e\u043a\u0430 \u0437\u0430\u043a\u0440\u044b\u0442.";
        }
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, text);
        long now = System.currentTimeMillis();
        if (now - told > 60_000) {
            told = now;
            plugin.getLogger().severe("The server is closed for players: " + why);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.logins().passed(event.getPlayer())) {
            ready(event.getPlayer());
        }
    }

    /** On the thread of the player. The login module calls it when it lets him in after the join. */
    public static void ready(Player player) {
        Bukkit.getPluginManager().callEvent(new PlayerReadyEvent(player, !player.hasPlayedBefore()));
    }
}
