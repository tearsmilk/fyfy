package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Attacker;
import me.tearsmilk.eventyfy.event.Phase;
import me.tearsmilk.eventyfy.event.Place;
import me.tearsmilk.eventyfy.event.Play;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;

import java.util.concurrent.ThreadLocalRandom;

/** The presents under the tree, snow, bells and lamps. */
public final class Presents implements Module, Play, Listener {

    private final EventyFyPlugin plugin;
    private volatile Party current;

    public Presents(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    // ---------------------------------------------------------------- the phases

    @Override
    public void prepare(Volcano v) {
        get(v);
    }

    @Override
    public void start(Volcano v, int ticks) {
        get(v).start(ticks);
    }

    @Override
    public void cooling(Volcano v, int ticks) {
        get(v).cooling(ticks);
    }

    private Party get(Volcano v) {
        synchronized (v) {
            if (v.eruption == null) {
                Party p = new Party(plugin, this, v);
                v.eruption = p;
                current = p;
            }
            return (Party) v.eruption;
        }
    }

    @Override
    public boolean finished(Volcano v) {
        Party p = (Party) v.eruption;
        return p != null && p.finished();
    }

    @Override
    public void end(Volcano v, boolean aborted) {
        Party p = (Party) v.eruption;
        if (p != null) {
            p.end(aborted);
            if (current == p) {
                current = null;
            }
        }
    }

    void broken(Party p, Throwable why) {
        plugin.trouble("Presents of " + p.volcano.id, why);
        try {
            p.end(true);
        } finally {
            current = current == p ? null : current;
        }
    }

    /** Presents and pieces of loot in the air and on the ground now. Any thread. */
    public int lying() {
        Party p = current;
        return p == null ? 0 : p.all();
    }

    /** Presents thrown so far by the tree that is active. Any thread. */
    public int thrown() {
        Party p = current;
        return p == null ? 0 : p.sent();
    }

    // ---------------------------------------------------------------- snow

    /** Snow falls around everybody who is near, a storm before the tree comes. */
    @Override
    public void second(Volcano v) {
        Phase phase = v.phase();
        double snow = v.kind.presents.snow * (phase == Phase.COUNTDOWN ? 0.3 : phase == Phase.TREMOR ? 1 + 2 * v.progress() : phase == Phase.GROWTH ? 2 : 1);
        Particle flake = Compat.particle("snowflake");
        if (snow <= 0 || flake == null) {
            return;
        }
        boolean storm = phase == Phase.TREMOR || phase == Phase.GROWTH;
        Place p = v.place();
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(player, () -> {
                Location l = player.getLocation();
                if (!l.getWorld().equals(p.world) || p.flatDistance(l) > p.reach + 40) {
                    return;
                }
                player.spawnParticle(flake, l.add(0, 5, 0), (int) Math.min(300, 45 * snow), 9, 4, 9, storm ? 0.12 : 0.01);
                if (storm && ThreadLocalRandom.current().nextInt(3) == 0) {
                    player.playSound(l, "entity.phantom.flap", 0.5f, 0.5f);
                }
            });
        }
    }

    // ---------------------------------------------------------------- players and presents

    private boolean present(Location block) {
        Party p = current;
        return p != null && p.isPresent(block);
    }

    /** The protection of the mountain has denied it already: that is no reason not to look. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || !present(event.getClickedBlock().getLocation())) {
            return;
        }
        event.setCancelled(true); // the block has no inventory for anybody
        Party p = current;
        if (event.getHand() == EquipmentSlot.HAND && p != null) {
            p.click(event.getPlayer(), event.getClickedBlock().getLocation());
        }
    }

    private boolean present(Inventory inventory) {
        Location l = current == null ? null : inventory.getLocation();
        return l != null && l.getWorld() != null && present(new Location(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ()));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(InventoryOpenEvent event) {
        if (present(event.getInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHopper(InventoryMoveItemEvent event) {
        if (current != null && (present(event.getDestination()) || present(event.getSource()))) {
            event.setCancelled(true);
        }
    }

    /** Whoever is hit by somebody drops the lid. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Party p = current;
        if (p == null || !(event.getEntity() instanceof Player)) {
            return;
        }
        Player by = Attacker.of(event.getDamager());
        if (by != null && !by.equals(event.getEntity())) {
            p.hit(event.getEntity().getUniqueId());
        }
    }
}
