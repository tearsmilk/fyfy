package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Worlds in different groups have different inventories. The name of the group whose things a player has with him is written
 * on the player himself: the server saves it in one file with the things, so the two can never disagree after a crash.
 * A change: 1. the things go to a file, on the disk; 2. he gets those of the other group and its name; 3. the server saves
 * him. Cut off before 3 he comes back as he was before 1. The file of the group he is in is old, it is not read.
 */
final class Groups implements Listener {

    static final String MAIN = "main";

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final File folder;
    private final NamespacedKey key;
    /** When somebody was told last that his things cannot be changed. */
    private final Map<UUID, Long> told = new ConcurrentHashMap<>();

    Groups(WorldsModule worlds, StartyFyPlugin plugin) {
        this.worlds = worlds;
        this.plugin = plugin;
        folder = new File(plugin.getDataFolder(), "data/world-things");
        key = Brand.key("world_group");
    }

    String of(org.bukkit.World w) {
        Realm r = worlds.of(w);
        String g = r == null ? null : r.get(Setting.GROUP);
        return g == null ? MAIN : g;
    }

    private File file(UUID id, String group) {
        return new File(folder, id + "/" + group + ".yml");
    }

    /** The group whose things he has with him, null = nobody has ever asked. */
    private String has(Player p) {
        return p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private boolean right(Player p) {
        return of(p.getWorld()).equals(has(p));
    }

    /** Gives him the things of the world he is in. On his thread. @return false when that is not possible now: then he must not touch anything */
    boolean settle(Player p) {
        if (right(p)) {
            return true;
        }
        if (p.isDead() || !p.isOnline() || !plugin.logins().passed(p)) {
            return false;
        }
        String to = of(p.getWorld());
        String has = has(p);
        if (has == null) { // his first login with this part, groups or not: what he has belongs where he is
            p.getPersistentDataContainer().set(key, PersistentDataType.STRING, to);
            return true;
        }
        File next = file(p.getUniqueId(), to);
        try {
            YamlConfiguration y = new YamlConfiguration();
            if (next.isFile()) {
                y.load(next);
            }
            p.closeInventory(); // what hangs on the pointer or lies in the crafting field goes back to him
            Runnable give = Things.to(p, y);
            GameMode mode = worlds.keeper().ownMode(p);
            YamlConfiguration mine = Things.of(p, mode);
            Runnable back = Things.to(p, mine);
            SafeFile.write(file(p.getUniqueId(), has), mine.saveToString());
            try {
                give.run();
            } catch (RuntimeException e) {
                back.run();
                throw e;
            }
            worlds.keeper().forget(p);
            p.getPersistentDataContainer().set(key, PersistentDataType.STRING, to);
            p.saveData();
            p.updateInventory();
            told.remove(p.getUniqueId());
            return true;
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            long now = System.currentTimeMillis();
            Long last = told.get(p.getUniqueId());
            if (last == null || now - last > 10_000) {
                told.put(p.getUniqueId(), now);
                plugin.trouble("The things of " + p.getName() + " were not changed from group " + has + " to " + to + " (" + next + "), he keeps what he has and can touch nothing in this world", e);
                plugin.messages().send(p, "worlds.things-stuck");
            }
            return false;
        }
    }

    /** Another UUID for the same player. */
    void move(UUID from, UUID to) throws IOException {
        move(folder, from, to);
    }

    /** Can be done again after a crash. What the new UUID had stays beside it as .before. */
    static void move(File folder, UUID from, UUID to) throws IOException {
        File a = new File(folder, from.toString());
        File b = new File(folder, to.toString());
        File[] files = a.listFiles();
        if (files == null) {
            return;
        }
        Files.createDirectories(b.toPath());
        for (File f : files) {
            File t = new File(b, f.getName());
            if (t.exists()) {
                Files.move(t.toPath(), new File(b, f.getName() + ".before").toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(f.toPath(), t.toPath());
        }
        Files.delete(a.toPath());
    }

    // ---------------------------------------------------------------- nothing may be done with the things of another group

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorld(PlayerChangedWorldEvent event) {
        settle(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        told.remove(event.getPlayer().getUniqueId());
    }

    /** Folia does not tell about a change of world: the first thing he does there changes his things and is not done itself. */
    private void hold(Entity who, Cancellable event) {
        if (who instanceof Player && !right((Player) who) && plugin.logins().passed((Player) who)) {
            settle((Player) who);
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (!right(event.getPlayer()) && plugin.logins().passed(event.getPlayer())) {
            event.setCancelled(true); // the thing goes back to him first
            plugin.sched().entity(event.getPlayer(), () -> settle(event.getPlayer()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        hold(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEntityEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEat(PlayerItemConsumeEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onShoot(EntityShootBowEvent event) {
        hold(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onThrow(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player) {
            hold((Player) event.getEntity().getShooter(), event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player && !right((Player) event.getPlayer()) && plugin.logins().passed((Player) event.getPlayer())) {
            event.setCancelled(true);
            plugin.sched().entity(event.getPlayer(), () -> settle((Player) event.getPlayer()));
        }
    }

    private void later(org.bukkit.entity.HumanEntity who, Cancellable event) {
        if (who instanceof Player && !right((Player) who) && plugin.logins().passed((Player) who)) {
            event.setCancelled(true);
            plugin.sched().entity(who, () -> settle((Player) who)); // it closes the window, not in the middle of a click
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        later(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        later(event.getWhoClicked(), event);
    }

    /** Nobody dies with the things of another group. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        hold(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onXp(PlayerExpChangeEvent event) {
        if (!right(event.getPlayer()) && plugin.logins().passed(event.getPlayer())) {
            event.setAmount(0);
        }
    }
}
