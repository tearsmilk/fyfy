package me.tearsmilk.eventyfy.eruption;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.api.VolcanoHeartEvent;
import me.tearsmilk.eventyfy.api.VolcanoLootEvent;
import me.tearsmilk.eventyfy.event.Ambience;
import me.tearsmilk.eventyfy.event.Play;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.loot.LootTable;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Loot in the air and on the ground, bombs, ash, streams, the heart. Called on the region thread of the place. */
public final class Eruptions implements Module, Play, Listener {

    private static final class Blame {
        final String cause;
        final long at = System.currentTimeMillis();

        Blame(String cause) {
            this.cause = cause;
        }
    }

    private final EventyFyPlugin plugin;
    private final Displays displays;
    private final Ambience ambience;
    private volatile Eruption current;
    private final Map<UUID, Blame> blames = new ConcurrentHashMap<>();

    public Eruptions(EventyFyPlugin plugin) {
        this.plugin = plugin;
        this.displays = new Displays(plugin);
        this.ambience = new Ambience(plugin);
    }

    @Override
    public void enable() {
        Bukkit.getPluginManager().registerEvents(displays, plugin);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public Displays displays() {
        return displays;
    }

    // ---------------------------------------------------------------- the phases

    /** RUMBLE begins: the mountain stands. */
    @Override
    public void prepare(Volcano v) {
        get(v);
    }

    /** ERUPTION begins and lasts so many ticks. */
    @Override
    public void start(Volcano v, int ticks) {
        get(v).start(ticks);
    }

    /** COOLING begins: no more bombs, the last loot, the heart lies in the crater. */
    @Override
    public void cooling(Volcano v, int ticks) {
        get(v).cooling(ticks);
    }

    @Override
    public void second(Volcano v) {
        ambience.second(v);
    }

    private Eruption get(Volcano v) {
        synchronized (v) {
            if (v.eruption == null) {
                Eruption e = new Eruption(plugin, this, v);
                v.eruption = e;
                current = e;
            }
            return (Eruption) v.eruption;
        }
    }

    /** Asked every second in COOLING, any thread: nothing is left to fight for, the phase may end early. */
    @Override
    public boolean finished(Volcano v) {
        Eruption e = (Eruption) v.eruption;
        return e != null && e.finished();
    }

    /**
     * Before the mountain sinks, in any phase from GROWTH on: remove everything, settle the heart, reward the most loot
     * (not when aborted). Safe to call twice. While the server stops it is called on the disabling thread: on Folia
     * entities may not be touched then.
     */
    @Override
    public void end(Volcano v, boolean aborted) {
        Eruption e = (Eruption) v.eruption;
        if (e != null) {
            e.end(aborted);
            if (current == e) {
                current = null;
            }
        }
    }

    /** An error inside: better no eruption than one that repeats it twenty times a second. */
    void broken(Eruption e, Throwable why) {
        plugin.trouble("Eruption of " + e.volcano.id, why);
        try {
            e.end(true);
        } finally {
            current = current == e ? null : current;
        }
    }

    /** Pieces in the air and on the ground now. Any thread. */
    public int lying() {
        Eruption e = current;
        return e == null ? 0 : e.lying;
    }

    /** Pieces thrown out so far by the volcano that is active. Any thread. */
    public int thrown() {
        Eruption e = current;
        return e == null ? 0 : e.thrown;
    }

    // ---------------------------------------------------------------- for other plugins

    void tellHeart(Volcano v, UUID player, String name) {
        Bukkit.getPluginManager().callEvent(new VolcanoHeartEvent(v, player, name));
    }

    // ---------------------------------------------------------------- the carrier of the heart

    private void lose(Player p, Location where) {
        Eruption e = current;
        if (e != null) {
            e.lose(p, where);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        lose(p, p.getLocation());
        Blame b = blames.remove(p.getUniqueId());
        if (b != null && System.currentTimeMillis() - b.at < 6000 && p.getKiller() == null && event.getDeathMessage() != null) {
            String text = plugin.messages().get("danger.death-" + b.cause, "player", p.getName());
            if (!text.isEmpty()) {
                event.setDeathMessage(text);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        lose(event.getPlayer(), event.getPlayer().getLocation());
        blames.remove(event.getPlayer().getUniqueId());
    }

    /** No pearl, no command and no portal carries the heart out. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || !event.getFrom().getWorld().equals(to.getWorld()) || event.getFrom().distanceSquared(to) > 4) {
            lose(event.getPlayer(), event.getFrom());
        }
    }

    private boolean tooHeavy(Player p) {
        Eruption e = current;
        if (e == null || !e.carries(p.getUniqueId())) {
            return false;
        }
        Compat.actionBar(p, plugin.messages().get("heart.too-heavy"));
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onVehicle(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player && tooHeavy((Player) event.getEntered())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && event.getEntity() instanceof Player && tooHeavy((Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    void blame(Player p, String cause) {
        blames.put(p.getUniqueId(), new Blame(cause));
    }
}
