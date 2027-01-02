package me.tearsmilk.startyfy.identity;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/** Tamed animals know their owner by the UUID: they get the new one as soon as they are loaded. */
final class Pets implements Listener {

    private final StartyFyPlugin plugin;
    private final Identities identities;

    @SuppressWarnings("unchecked")
    Pets(StartyFyPlugin plugin, Identities identities) {
        this.plugin = plugin;
        this.identities = identities;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        try { // since 1.17 the animals come later than their chunk
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("org.bukkit.event.world.EntitiesLoadEvent");
            Method entities = type.getMethod("getEntities");
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.LOWEST, (l, event) -> {
                if (identities.any() && type.isInstance(event)) {
                    try {
                        ((List<Entity>) entities.invoke(event)).forEach(this::look);
                    } catch (ReflectiveOperationException e) {
                        plugin.trouble("Tamed animals", e);
                    }
                }
            }, plugin);
        } catch (ReflectiveOperationException e) {
            // 1.16: they come with the chunk
        }
    }

    private void look(Entity e) {
        if (!(e instanceof Tameable) || ((Tameable) e).getOwner() == null) {
            return;
        }
        UUID owner = ((Tameable) e).getOwner().getUniqueId();
        UUID now = identities.current(owner);
        if (!now.equals(owner)) {
            ((Tameable) e).setOwner(Bukkit.getOfflinePlayer(now));
        }
    }

    /** The chunks that are loaded now. */
    void loaded() {
        plugin.sched().global(() -> {
            for (World w : Bukkit.getWorlds()) {
                for (Chunk c : w.getLoadedChunks()) {
                    plugin.sched().regionLater(c.getBlock(8, 64, 8).getLocation(), () -> {
                        for (Entity e : c.getEntities()) {
                            look(e);
                        }
                    }, 1L);
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLoad(ChunkLoadEvent event) {
        if (identities.any() && !event.isNewChunk()) {
            for (Entity e : event.getChunk().getEntities()) {
                look(e);
            }
        }
    }

    /** A parrot from a shoulder. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSpawn(CreatureSpawnEvent event) {
        if (identities.any()) {
            look(event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouch(PlayerInteractEntityEvent event) {
        if (identities.any()) {
            look(event.getRightClicked());
        }
    }
}
