package me.tearsmilk.skillsfy.data;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;

/** Loads and saves the players: plugins/SkillsFy/players/UUID.yml. Online players are always in memory. */
public final class DataService implements Listener {

    private static final UUID SERVER = new UUID(0, 0);

    private final SkillsFyPlugin plugin;
    private final File folder;
    private final NamespacedKey seqKey;
    private final ConcurrentHashMap<UUID, Profile> profiles = new ConcurrentHashMap<>();
    /** Out of memory unless somebody still uses them. */
    private final ConcurrentHashMap<UUID, WeakReference<Profile>> forgotten = new ConcurrentHashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SkillsFy data");
        t.setDaemon(true);
        return t;
    });
    private final Tops tops;
    private volatile long saveMillis = 30_000;
    private volatile long lastSave = System.currentTimeMillis();

    public DataService(SkillsFyPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "players");
        this.seqKey = new NamespacedKey(plugin, "seq");
        this.tops = new Tops(plugin, folder);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was switched on while they play
            joined(p);
        }
        io.execute(tops::load);
        plugin.sched().globalTimer(() -> {
            if (!io.isShutdown()) {
                io.execute(this::tick);
            }
        }, 20L * 5);
    }

    public void reload() {
        saveMillis = Math.max(5, plugin.getConfig().getInt("data.save-seconds")) * 1000L;
        tops.reload();
    }

    /** Everything to the disk. Afterwards nothing is saved any more. */
    public void stop() {
        if (io.isShutdown()) {
            return;
        }
        io.shutdown();
        try {
            if (!io.awaitTermination(20, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("The disk is slow, still waiting for the data of players");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        profiles.values().forEach(this::save);
        tops.save();
    }

    public Tops tops() {
        return tops;
    }

    // ---------------------------------------------------------------- reading

    /** Data of an online player, never null. */
    public Profile get(Player player) {
        Profile p = profiles.get(player.getUniqueId());
        return p == null ? load(player.getUniqueId()) : p;
    }

    /** What is in memory, or null. Any thread. */
    public Profile loaded(UUID id) {
        return profiles.get(id);
    }

    /** Things of the whole server, for example its boosters. */
    public Profile server() {
        return load(SERVER);
    }

    /** Anybody, also offline. Reads the disk: not on a game thread, use {@link #with}. Someone who never played gets empty data. */
    public Profile load(UUID id) {
        Profile p = profiles.computeIfAbsent(id, i -> {
            WeakReference<Profile> old = forgotten.remove(i);
            Profile same = old == null ? null : old.get(); // somebody still holds it, a menu for example: there must never be two
            if (same == null) {
                same = read(i);
                same.keep = this::keep;
            }
            return same;
        });
        p.lastUsed = System.currentTimeMillis();
        return p;
    }

    private void keep(Profile p) {
        if (profiles.get(p.id) != p && !p.isBroken()) {
            profiles.putIfAbsent(p.id, p);
        }
    }

    /**
     * Gets the data of anybody without waiting for the disk.
     * @param then on the thread of the viewer, or the global one when viewer is not an entity
     */
    public void with(UUID id, Object viewer, Consumer<Profile> then) {
        Profile p = profiles.get(id);
        if (p != null) {
            p.lastUsed = System.currentTimeMillis();
            back(viewer, () -> then.accept(p));
        } else if (!io.isShutdown()) {
            io.execute(() -> {
                Profile read = load(id);
                back(viewer, () -> then.accept(read));
            });
        }
    }

    private void back(Object viewer, Runnable task) {
        if (viewer instanceof Entity) {
            plugin.sched().with((Entity) viewer, task);
        } else {
            plugin.sched().global(task);
        }
    }

    /** The player of this name who has data here, else one the server knows, or null. Any thread, never asks the network. */
    public UUID find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        UUID known = tops.find(name);
        if (known != null) {
            return known;
        }
        try {
            UUID id = UUID.fromString(name);
            return id.equals(SERVER) ? null : id;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private File file(UUID id) {
        return id.equals(SERVER) ? new File(plugin.getDataFolder(), "server.yml") : new File(folder, id + ".yml");
    }

    private Profile read(UUID id) {
        File f = file(id);
        if (!f.exists()) {
            return new Profile(id, f, new Data(), null);
        }
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.load(f);
            return new Profile(id, f, Data.read(y), null);
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            plugin.getLogger().severe(f.getPath() + " cannot be read. Its player has no skills until the file is repaired or deleted and he joins again; "
                    + "the file is not touched. " + e);
            return new Profile(id, f, new Data(), String.valueOf(e));
        }
    }

    // ---------------------------------------------------------------- saving

    private void tick() {
        try {
            long now = System.currentTimeMillis();
            if (now - lastSave >= saveMillis) {
                lastSave = now;
                profiles.values().forEach(this::save);
            }
            for (Profile p : profiles.values()) {
                if (now - p.lastUsed > 600_000 && !p.id.equals(SERVER) && Bukkit.getPlayer(p.id) == null) {
                    save(p);
                    profiles.computeIfPresent(p.id, (id, same) -> {
                        if (now - same.lastUsed <= 600_000 || same.dirty()) {
                            return same;
                        }
                        forgotten.put(id, new WeakReference<>(same));
                        return null;
                    });
                }
            }
            forgotten.values().removeIf(r -> r.get() == null);
            tops.tick();
        } catch (RuntimeException e) {
            plugin.trouble("Saving", e);
        }
    }

    /** On this thread, waits for the disk. */
    public boolean saveNow(Profile p) {
        return !p.isBroken() && save(p);
    }

    private boolean save(Profile p) {
        try {
            p.save();
            if (!p.isBroken() && !p.id.equals(SERVER)) {
                tops.update(p.id, p.view());
            }
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "The data of " + p.id + " could not be saved, it is tried again", e);
            return false;
        }
    }

    /** Writes the newest data, then runs the code: what is given out in it can never be given twice after a crash. Nothing runs when the disk fails. */
    public void saved(Profile p, Object viewer, Runnable then) {
        if (!io.isShutdown()) {
            io.execute(() -> {
                if (save(p)) {
                    back(viewer, then);
                }
            });
        }
    }

    // ---------------------------------------------------------------- exchanges with the inventory

    /**
     * Exchanges something in the inventory (or ender chest) against data: a scroll against XP, a claim against an item. After a crash
     * either both happened or none, because the number of the exchange is saved by the server together with the inventory.
     * On the thread of the player; waits for the disk, so only for things people do by hand.
     * @param editor the change of the data; false = nothing happens
     * @param inventory the change of the inventory, it must succeed: look for the item and the room before
     */
    public boolean bound(Player player, Predicate<Data> editor, Runnable inventory) {
        Profile p = get(player);
        try {
            if (!p.exchange(editor)) {
                return false;
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "The data of " + player.getName() + " could not be saved, nothing was exchanged", e);
            return false;
        }
        player.getPersistentDataContainer().set(seqKey, PersistentDataType.LONG, p.view().seq);
        inventory.run();
        // Now the player file knows it too, before he can hand the item to somebody else.
        player.saveData();
        p.settle(p.view().seq);
        return true;
    }

    private void joined(Player player) {
        Profile p = get(player);
        if (p.isBroken()) {
            profiles.remove(player.getUniqueId(), p); // perhaps it has been repaired
            p = get(player);
        }
        int undone = p.settle(player.getPersistentDataContainer().getOrDefault(seqKey, PersistentDataType.LONG, 0L));
        if (undone > 0) {
            plugin.getLogger().info("The server stopped before it saved the inventory of " + player.getName() + ": " + undone
                    + " exchange(s) with it were taken back in his skills too");
        }
        if (!p.view().name.equals(player.getName())) {
            p.edit(d -> {
                d.name = player.getName();
                return true;
            });
        }
    }

    // ---------------------------------------------------------------- events

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            load(e.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        joined(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Profile p = profiles.get(e.getPlayer().getUniqueId());
        if (p != null && !io.isShutdown()) {
            p.lastUsed = System.currentTimeMillis();
            io.execute(() -> save(p));
        }
    }

    /** For names in lists. */
    public String name(UUID id) {
        Profile p = profiles.get(id);
        String name = p == null || p.view().name.isEmpty() ? tops.name(id) : p.view().name;
        if (name == null) {
            OfflinePlayer o = Bukkit.getOfflinePlayer(id);
            name = o.getName();
        }
        return name == null ? id.toString().substring(0, 8) : name;
    }
}
