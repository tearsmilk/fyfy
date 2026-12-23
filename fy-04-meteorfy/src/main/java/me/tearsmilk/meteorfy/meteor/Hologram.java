package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines over the meteorite. The stands are never saved with the world and are
 * spawned again when they are gone, so neither a crash nor an unload leaves copies.
 */
public final class Hologram implements Listener {

    private static final double LINE = 0.27;

    private final MeteorFyPlugin plugin;
    private final NamespacedKey key;
    private final List<ArmorStand> stands = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();

    public Hologram(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "hologram");
    }

    /** Safe from any thread. */
    public void update(Meteor m) {
        if (plugin.getConfig().getBoolean("hologram.enabled", true)) {
            Location at = m.site.at(Shape.center(m.type) + m.type.size + 1
                    + plugin.getConfig().getDouble("hologram.height", 1));
            plugin.sched().regionLater(at, () -> show(m, at), 1L);
        }
    }

    private synchronized void show(Meteor m, Location at) {
        if (m.state() != Meteor.State.LANDED || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        List<String> wanted = new ArrayList<>();
        for (String line : plugin.messages().rawList("hologram")) {
            wanted.add(Messages.shared(line, plugin.meteors().values(m)));
        }
        boolean valid = stands.size() == wanted.size();
        for (ArmorStand a : stands) {
            valid &= a.isValid();
        }
        if (!valid) {
            clear();
            for (int i = 0; i < wanted.size(); i++) {
                ArmorStand a = (ArmorStand) at.getWorld().spawnEntity(at.clone().add(0, (wanted.size() - 1 - i) * LINE, 0), EntityType.ARMOR_STAND);
                a.setVisible(false);
                a.setMarker(true);
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setPersistent(false);
                a.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
                stands.add(a);
                texts.add("");
            }
        }
        for (int i = 0; i < wanted.size(); i++) {
            if (!wanted.get(i).equals(texts.get(i))) {
                stands.get(i).setCustomName(wanted.get(i));
                stands.get(i).setCustomNameVisible(!wanted.get(i).isEmpty());
                texts.set(i, wanted.get(i));
            }
        }
    }

    public synchronized void clear() {
        for (ArmorStand a : stands) {
            if (plugin.isEnabled()) {
                plugin.sched().entity(a, a::remove);
            } else {
                try {
                    a.remove();
                } catch (RuntimeException ignored) {
                    // Folia is shutting down; the stand is not saved anyway
                }
            }
        }
        stands.clear();
        texts.clear();
    }

    private boolean ours(Entity e) {
        return e.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    @EventHandler
    public void onArmor(PlayerArmorStandManipulateEvent event) {
        if (ours(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }
}
