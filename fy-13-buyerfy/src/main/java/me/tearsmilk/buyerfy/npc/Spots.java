package me.tearsmilk.buyerfy.npc;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.util.OwnerFiles;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Buyers that stand in the world: villagers, and blocks that open the menu. The villagers are never saved with the
 * world, the plugin puts them where spots.yml says as soon as the place is loaded.
 */
public final class Spots implements Listener {

    /** "world x y z yaw" */
    private final Map<String, String> npcs = new ConcurrentHashMap<>();
    /** "world x y z" */
    private final Map<String, Boolean> blocks = new ConcurrentHashMap<>();
    private final Map<String, Entity> standing = new ConcurrentHashMap<>();
    private final BuyerFyPlugin plugin;
    private final OwnerFiles files;
    private final File file;
    private final NamespacedKey key;

    public Spots(BuyerFyPlugin plugin, OwnerFiles files) {
        this.plugin = plugin;
        this.files = files;
        this.file = new File(plugin.getDataFolder(), "spots.yml");
        this.key = new NamespacedKey(plugin, "npc");
    }

    public void load() {
        YamlConfiguration y = file.exists() ? files.load(file) : new YamlConfiguration();
        if (y == null) {
            return; // the console says why; what was there before goes on
        }
        npcs.clear();
        blocks.clear();
        if (y.isConfigurationSection("npcs")) {
            y.getConfigurationSection("npcs").getValues(false).forEach((id, at) -> npcs.put(id, String.valueOf(at)));
        }
        y.getStringList("blocks").forEach(at -> blocks.put(at, true));
        clear();
    }

    private synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        npcs.forEach((id, at) -> y.set("npcs." + id, at));
        y.set("blocks", new ArrayList<>(blocks.keySet()));
        files.save(file, y);
    }

    // ---------------------------------------------------------------- villagers

    public List<String> list() {
        List<String> out = new ArrayList<>();
        npcs.forEach((id, at) -> out.add(id + ": " + at));
        blocks.keySet().forEach(at -> out.add("block: " + at));
        out.sort(null);
        return out;
    }

    private static Location place(String text) {
        String[] f = text.split(" ");
        int n = f.length;
        try {
            World w = Bukkit.getWorld(String.join(" ", Arrays.copyOf(f, n - 4))); // the name of a world may have spaces
            return w == null ? null : new Location(w, Double.parseDouble(f[n - 4]), Double.parseDouble(f[n - 3]), Double.parseDouble(f[n - 2]), Float.parseFloat(f[n - 1]), 0);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException | NegativeArraySizeException e) {
            return null;
        }
    }

    /** Where the player stands, looking the way he looks. @return its name */
    public String create(Location at) {
        int n = 1;
        while (npcs.containsKey("buyer" + n)) {
            n++;
        }
        npcs.put("buyer" + n, String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.0f", at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), at.getYaw()));
        save();
        tick();
        return "buyer" + n;
    }

    /** The nearest one within a few steps. On the thread of the player. @return its name or null */
    public String removeNear(Location at) {
        String best = null;
        double way = 36;
        for (Map.Entry<String, String> e : npcs.entrySet()) {
            Location l = place(e.getValue());
            if (l != null && l.getWorld().equals(at.getWorld()) && l.distanceSquared(at) < way) {
                way = l.distanceSquared(at);
                best = e.getKey();
            }
        }
        if (best != null) {
            npcs.remove(best);
            remove(standing.remove(best));
            save();
        }
        return best;
    }

    /** Whether a buyer stands within so many blocks. */
    public boolean near(Location at, double radius) {
        for (String text : npcs.values()) {
            Location l = place(text);
            if (l != null && l.getWorld().equals(at.getWorld()) && l.distanceSquared(at) <= radius * radius) {
                return true;
            }
        }
        return false;
    }

    /** Every second, any thread. */
    public void tick() {
        npcs.forEach((id, text) -> {
            Location at = place(text);
            if (at != null && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                plugin.sched().regionLater(at, () -> stand(id, text, at), 1L);
            }
        });
    }

    private void stand(String id, String text, Location at) {
        Entity old = standing.get(id);
        if (!text.equals(npcs.get(id)) || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                || old != null && old.isValid() && old.getLocation().distanceSquared(at) < 0.05) {
            return;
        }
        remove(old);
        for (Entity e : at.getWorld().getNearbyEntities(at, 1, 2, 1)) {
            if (id.equals(e.getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
                e.remove();
            }
        }
        Villager v = (Villager) at.getWorld().spawnEntity(at, EntityType.VILLAGER);
        v.setAdult();
        v.setAI(false);
        v.setSilent(true);
        v.setInvulnerable(true);
        v.setCollidable(false);
        v.setPersistent(false);
        v.setRemoveWhenFarAway(false);
        v.setCustomName(plugin.messages().get("npc-name"));
        v.setCustomNameVisible(true);
        v.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        standing.put(id, v);
    }

    private void remove(Entity e) {
        if (e == null) {
            return;
        }
        if (plugin.isEnabled()) {
            plugin.sched().entity(e, e::remove);
        } else {
            try {
                e.remove();
            } catch (RuntimeException ignored) {
                // Folia is shutting down; the entity is not saved anyway
            }
        }
    }

    public void clear() {
        standing.values().forEach(this::remove);
        standing.clear();
    }

    private boolean ours(Entity e) {
        return e.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent event) {
        if (ours(event.getRightClicked())) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                plugin.sched().entity(event.getPlayer(), () -> plugin.menus().open(event.getPlayer()));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Lightning makes a witch of a villager, a zombie one of its own. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChange(EntityTransformEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- blocks

    private static String at(Block b) {
        return b.getWorld().getName() + " " + b.getX() + " " + b.getY() + " " + b.getZ();
    }

    /** @return false when it was one already */
    public boolean addBlock(Block b) {
        boolean fresh = blocks.put(at(b), true) == null;
        save();
        return fresh;
    }

    public boolean removeBlock(Block b) {
        boolean was = blocks.remove(at(b)) != null;
        save();
        return was;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && !blocks.isEmpty() && blocks.containsKey(at(event.getClickedBlock()))) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                Player p = event.getPlayer();
                plugin.sched().entity(p, () -> plugin.menus().open(p));
            }
        }
    }

    /** /buyerfy block remove comes first: otherwise the chest is gone and the place still opens the menu. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocks.containsKey(at(event.getBlock()))) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "general.buyer-block");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> blocks.containsKey(at(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> blocks.containsKey(at(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent event) {
        event.setCancelled(event.getBlocks().stream().anyMatch(b -> blocks.containsKey(at(b))));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent event) {
        event.setCancelled(event.getBlocks().stream().anyMatch(b -> blocks.containsKey(at(b))));
    }
}
