package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hologram and buyer of every mine. The entities are never saved with the world:
 * they are spawned again when their chunk is loaded, so a crash cannot leave copies.
 */
public final class Displays implements Listener {

    private static final double LINE = 0.27;

    private static final class Shown {
        final List<ArmorStand> lines = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        Location at;
    }

    private final MinesFyPlugin plugin;
    private final NamespacedKey key;
    private final Map<String, Shown> holograms = new ConcurrentHashMap<>();
    private final Map<String, Entity> buyers = new ConcurrentHashMap<>();

    public Displays(MinesFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "mine");
    }

    public void tick() {
        for (Mine m : plugin.store().mines()) {
            update(m);
        }
    }

    private static boolean loaded(Location at) {
        return at != null && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    /** Safe to call from any thread. */
    public void update(Mine m) {
        Location holo = m.point(m.hologram);
        if (loaded(holo)) {
            plugin.sched().regionLater(holo, () -> hologram(m, holo), 1L);
        } else if (holo == null) {
            clearHologram(m.id);
        }
        Location buyer = m.point(m.buyer);
        if (loaded(buyer)) {
            plugin.sched().regionLater(buyer, () -> buyer(m, buyer), 1L);
        } else if (buyer == null) {
            clearBuyer(m.id);
        }
    }

    private void hologram(Mine m, Location at) {
        if (plugin.store().mine(m.id) != m || !loaded(at)) {
            return;
        }
        Shown shown = holograms.computeIfAbsent(m.id, k -> new Shown());
        List<String> texts = lines(m);
        boolean valid = at.equals(shown.at) && shown.lines.size() == texts.size();
        for (ArmorStand a : shown.lines) {
            valid &= a.isValid();
        }
        if (!valid) {
            for (ArmorStand a : shown.lines) {
                remove(a);
            }
            shown.lines.clear();
            shown.texts.clear();
            leftovers(at, m.id, ArmorStand.class);
            for (int i = 0; i < texts.size(); i++) {
                ArmorStand a = (ArmorStand) at.getWorld().spawnEntity(at.clone().add(0, (texts.size() - 1 - i) * LINE, 0), EntityType.ARMOR_STAND);
                a.setVisible(false);
                a.setMarker(true);
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setPersistent(false);
                a.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
                shown.lines.add(a);
                shown.texts.add("");
            }
            shown.at = at;
        }
        for (int i = 0; i < texts.size(); i++) {
            if (!texts.get(i).equals(shown.texts.get(i))) {
                shown.lines.get(i).setCustomName(texts.get(i));
                shown.lines.get(i).setCustomNameVisible(!texts.get(i).isEmpty());
                shown.texts.set(i, texts.get(i));
            }
        }
    }

    private List<String> lines(Mine m) {
        List<String> out = new ArrayList<>();
        String[] info = plugin.info().values(m);
        for (String line : plugin.messages().rawList("hologram.lines")) {
            if (line.contains("{blocks}")) {
                for (String b : plugin.info().blocks(plugin.store().type(m.current), plugin.getConfig().getInt("hologram.max-blocks", 5))) {
                    out.add(Messages.format(null, line.replace("{blocks}", b)));
                }
            } else {
                out.add(Messages.format(null, line, info));
            }
        }
        return out;
    }

    private void buyer(Mine m, Location at) {
        Entity old = buyers.get(m.id);
        if (old != null && old.isValid() && old.getLocation().distanceSquared(at) < 0.01 || plugin.store().mine(m.id) != m || !loaded(at)) {
            return;
        }
        if (old != null) {
            remove(old);
        }
        leftovers(at, m.id, Villager.class);
        Villager v = (Villager) at.getWorld().spawnEntity(at, EntityType.VILLAGER);
        v.setAdult();
        v.setAI(false);
        v.setSilent(true);
        v.setInvulnerable(true);
        v.setCollidable(false);
        v.setPersistent(false);
        v.setRemoveWhenFarAway(false);
        v.setCustomName(plugin.messages().get("buyer.npc-name", "mine", m.name));
        v.setCustomNameVisible(true);
        v.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
        buyers.put(m.id, v);
    }

    private void leftovers(Location at, String id, Class<? extends Entity> type) {
        for (Entity e : at.getWorld().getNearbyEntities(at, 2, 8, 2)) {
            if (type.isInstance(e) && id.equals(e.getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
                e.remove();
            }
        }
    }

    private void remove(Entity e) {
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

    private void clearHologram(String id) {
        Shown shown = holograms.remove(id);
        if (shown != null) {
            shown.lines.forEach(this::remove);
        }
    }

    private void clearBuyer(String id) {
        Entity e = buyers.remove(id);
        if (e != null) {
            remove(e);
        }
    }

    public void clear(String id) {
        clearHologram(id);
        clearBuyer(id);
    }

    public void clearAll() {
        new ArrayList<>(holograms.keySet()).forEach(this::clearHologram);
        new ArrayList<>(buyers.keySet()).forEach(this::clearBuyer);
    }

    private String mineOf(Entity e) {
        return e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent event) {
        String id = mineOf(event.getRightClicked());
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        Mine m = plugin.store().mine(id);
        if (m != null && event.getHand() == EquipmentSlot.HAND) {
            plugin.sched().entity(player, () -> plugin.menus().buyer(player, m));
        }
    }

    @EventHandler
    public void onArmor(PlayerArmorStandManipulateEvent event) {
        if (mineOf(event.getRightClicked()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (mineOf(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }
}
