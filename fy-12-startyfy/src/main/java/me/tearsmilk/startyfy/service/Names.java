package me.tearsmilk.startyfy.service;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.LineStore;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who has ever played here, so that a name is found without asking the network. */
public final class Names implements Listener {

    private final StartyFyPlugin plugin;
    private final LineStore store;
    private final Map<String, UUID> ids = new ConcurrentHashMap<>();
    /** The name as he writes it, as he was seen last. */
    private final Map<UUID, String> shown = new ConcurrentHashMap<>();

    public Names(StartyFyPlugin plugin) {
        this.plugin = plugin;
        store = new LineStore(new File(plugin.getDataFolder(), "data/names.txt"));
        Map<String, String[]> known = java.util.Collections.emptyMap();
        try {
            known = store.load();
        } catch (IOException e) { // only a help for commands with a name
            plugin.trouble("data/names.txt", e);
        }
        known.forEach((name, f) -> {
            try {
                UUID id = UUID.fromString(f[0]);
                ids.put(name, id);
                shown.put(id, f.length > 1 && f[1].equalsIgnoreCase(name) ? f[1] : name);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("data/names.txt: a wrong line for " + name);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        seen(event.getPlayer());
    }

    private void seen(Player p) {
        String key = p.getName().toLowerCase(Locale.ROOT);
        String name = p.getName();
        boolean same = p.getUniqueId().equals(ids.put(key, p.getUniqueId())) & name.equals(shown.put(p.getUniqueId(), name));
        if (!same) {
            String id = p.getUniqueId().toString();
            plugin.io(() -> {
                try {
                    store.put(key, id, name);
                } catch (IOException e) {
                    plugin.trouble("data/names.txt", e);
                }
            });
        }
    }

    /** The name has another UUID now. */
    public void moved(String name, UUID id) {
        String key = name.toLowerCase(Locale.ROOT);
        if (!id.equals(ids.put(key, id))) {
            plugin.io(() -> {
                try {
                    store.put(key, id.toString());
                } catch (IOException e) {
                    plugin.trouble("data/names.txt", e);
                }
            });
        }
    }

    /**
     * The name of a player for a message, never null: what the server knows, else the name he had here last, else what
     * was typed, else the start of his UUID. After a restart the server does not always know the names of those who are away.
     */
    public String name(OfflinePlayer o, String typed) {
        return pick(o == null ? null : o.getName(), o == null ? null : shown.get(o.getUniqueId()), typed, o == null ? null : o.getUniqueId());
    }

    static String pick(String server, String last, String typed, UUID id) {
        if (server != null && !server.isEmpty()) {
            return server;
        }
        if (last != null && !last.isEmpty()) {
            return last;
        }
        if (typed != null && !typed.isEmpty()) {
            return typed;
        }
        return id == null ? "?" : id.toString().substring(0, 8);
    }

    /** null when nobody with this name has played here */
    public OfflinePlayer find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        UUID bound = plugin.identities().linked(name);
        UUID id = bound != null ? bound : ids.get(name.toLowerCase(Locale.ROOT));
        if (id != null) {
            return Bukkit.getOfflinePlayer(id);
        }
        try { // those who played before StartyFy came
            return (OfflinePlayer) Bukkit.class.getMethod("getOfflinePlayerIfCached", String.class).invoke(null, name);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
