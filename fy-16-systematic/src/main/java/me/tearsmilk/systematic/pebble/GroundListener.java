package me.tearsmilk.systematic.pebble;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.exchange.Ledger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pebbles on the ground where somebody has left the server. The game saves players and chunks at different times, so after
 * a crash they could lie there and be in an inventory too, or nowhere. That is why every stack has an id in the journal,
 * and the journal decides: what is not in it does not lie there, what is missing is laid down again. Main thread.
 */
public final class GroundListener implements Listener {

    /** On the entity and not on the item: pebbles from different places still go into one stack. */
    private static final NamespacedKey ID = new NamespacedKey("systematic", "pebble-ground");
    private final SystematicPlugin plugin;
    private final Ledger ledger;
    private final Pebble pebble;
    private final Carry carry;
    /** Its id -> the entity that is the real one. */
    private final Map<String, UUID> live = new HashMap<>();

    public GroundListener(SystematicPlugin plugin, Ledger ledger, Pebble pebble, Carry carry) {
        this.plugin = plugin;
        this.ledger = ledger;
        this.pebble = pebble;
        this.carry = carry;
    }

    private void broken(IOException e) {
        plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
    }

    private static String id(Entity e) {
        return e instanceof Item ? e.getPersistentDataContainer().get(ID, PersistentDataType.STRING) : null;
    }

    /** He goes. In one line they leave him and lie on the ground. @param cursor how many of them hang on his cursor */
    void leave(Player p, int cursor) {
        int n = carry.count(p) + cursor;
        if (n == 0) {
            return;
        }
        Location at = p.getLocation();
        long number = 0;
        try {
            number = ledger.drop(p.getUniqueId(), p.getName(), n, carry.number(p), at.getWorld().getName(), at.getX(), at.getY(), at.getZ());
        } catch (IOException e) {
            broken(e); // they fall all the same, only a crash is not covered
        }
        carry.remove(p, Integer.MAX_VALUE);
        if (cursor > 0) {
            p.setItemOnCursor(null);
        }
        if (number == 0) {
            carry.lay(at, n);
        } else {
            carry.save(p, number);
            ledger.ground(number).forEach(this::lay);
        }
        plugin.getLogger().info(p.getName() + " has left, his " + n + " pebbles lie at " + at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
    }

    private void lay(Ledger.Ground g) {
        World w = Bukkit.getWorld(g.world());
        if (w != null) {
            w.dropItem(new Location(w, g.x(), g.y(), g.z()), pebble.create(g.n()), i -> {
                i.getPersistentDataContainer().set(ID, PersistentDataType.STRING, g.id());
                i.setVelocity(new Vector());
            });
        }
    }

    // ---------------------------------------------------------------- what may lie there

    /** New, or its chunk was loaded. */
    @EventHandler
    public void onAdd(EntityAddToWorldEvent e) {
        if (e.getEntity() instanceof Item i) {
            added(i);
        }
    }

    private void added(Item i) {
        String id = id(i);
        if (id == null) {
            return;
        }
        Ledger.Ground g = ledger.ground(id);
        UUID other = live.get(id);
        if (g == null || other != null && !other.equals(i.getUniqueId()) && Bukkit.getEntity(other) != null) {
            i.setPickupDelay(Short.MAX_VALUE);
            plugin.sched().globalLater(i::remove, 1); // not while the game is adding it
            if (g == null) {
                plugin.getLogger().info(i.getItemStack().getAmount() + " pebbles at " + i.getWorld().getName() + " " + i.getLocation().getBlockX() + " " + i.getLocation().getBlockY() + " " + i.getLocation().getBlockZ()
                        + " were picked up before the server died, the chunk did not know that. They are taken away");
            }
            return;
        }
        live.put(id, i.getUniqueId());
        if (i.getItemStack().getAmount() != g.n()) { // a part was picked up, and the chunk is older
            plugin.sched().globalLater(() -> {
                Ledger.Ground now = ledger.ground(id);
                if (i.isValid() && now != null) {
                    i.setItemStack(pebble.create(now.n()));
                }
            }, 1);
        }
    }

    /** Whatever takes it out of the world: fire, lava, the void, time, a plugin that cleans up. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveEvent e) {
        String id = id(e.getEntity());
        if (id == null || !e.getEntity().getUniqueId().equals(live.get(id))) {
            return;
        }
        live.remove(id);
        if (e.getCause() != EntityRemoveEvent.Cause.UNLOAD) {
            try {
                ledger.gone(id);
            } catch (IOException x) {
                broken(x);
            }
        }
    }

    /** Two stacks with one id would be one too many. */
    @EventHandler(ignoreCancelled = true)
    public void onMerge(ItemMergeEvent e) {
        if (id(e.getEntity()) != null || id(e.getTarget()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        missing(e.getChunk());
    }

    /** After a crash the chunk may be older than the drop. */
    private void missing(Chunk c) {
        for (Ledger.Ground g : ledger.ground()) {
            if ((int) Math.floor(g.x()) >> 4 != c.getX() || (int) Math.floor(g.z()) >> 4 != c.getZ() || !g.world().equals(c.getWorld().getName())) {
                continue;
            }
            plugin.sched().globalLater(() -> { // all entities of the chunk are there by then
                Ledger.Ground now = ledger.ground(g.id());
                if (now != null && !live.containsKey(g.id()) && c.isLoaded()) {
                    plugin.getLogger().info(now.n() + " pebbles that lay at " + g.world() + " " + (int) Math.floor(g.x()) + " " + (int) Math.floor(g.y()) + " " + (int) Math.floor(g.z())
                            + " were not saved when the server died. They lie there again");
                    lay(now);
                }
            }, 1);
        }
    }

    /** What was loaded before this plugin. */
    void checkAll() {
        for (World w : Bukkit.getWorlds()) {
            w.getEntitiesByClass(Item.class).forEach(this::added);
            for (Chunk c : w.getLoadedChunks()) {
                if (c.isEntitiesLoaded()) {
                    missing(c);
                }
            }
        }
    }

    // ---------------------------------------------------------------- picking up

    /** Instead of the game: the journal first, then his inventory and his file, then the ground. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        Item i = e.getItem();
        String id = id(i);
        if (id == null || !(e.getEntity() instanceof Player p)) {
            return;
        }
        e.setCancelled(true);
        Ledger.Ground g = ledger.ground(id);
        int n = g == null ? 0 : Math.min(g.n(), carry.room(p));
        if (n == 0 || !i.getUniqueId().equals(live.get(id))) {
            return;
        }
        try {
            long number = ledger.pick(p.getUniqueId(), p.getName(), n, carry.number(p), id);
            if (number == 0) {
                return;
            }
            carry.add(p, n);
            carry.save(p, number);
        } catch (IOException x) {
            broken(x);
            i.setPickupDelay(100);
            return;
        }
        p.playPickupItemAnimation(i, n);
        if (n == g.n()) {
            i.remove();
        } else {
            i.setItemStack(pebble.create(g.n() - n));
        }
    }
}
