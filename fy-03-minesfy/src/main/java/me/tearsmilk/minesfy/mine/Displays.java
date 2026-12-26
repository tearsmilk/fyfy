package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.util.Messages;
import me.tearsmilk.minesfy.util.Panels;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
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
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Hologram and buyer of every mine. The entities are never saved with the world:
 * they are spawned again when their chunk is loaded, so a crash cannot leave copies.
 */
public final class Displays implements Listener {

    private static final double LINE = 0.27;
    private static final float CUBE = 0.7f;

    private static final class Shown {
        // read by the spinning timer while a region thread fills it
        final List<Entity> entities = new CopyOnWriteArrayList<>();
        final List<Entity> spinning = new CopyOnWriteArrayList<>();
        final List<String> texts = new ArrayList<>();
        Location at;
        Mine.Look look;
        Mine.Turn turn;
        BlockData block;
    }

    private final MinesFyPlugin plugin;
    private final NamespacedKey key;
    private float angle;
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
        Mine.Look look = Panels.supported() ? m.look : Mine.Look.LINES;
        boolean valid = at.equals(shown.at) && shown.look == look && shown.turn == m.turn && shown.texts.size() == texts.size() && !shown.entities.isEmpty();
        for (Entity e : shown.entities) {
            valid &= e.isValid();
        }
        if (!valid) {
            shown.entities.forEach(this::remove);
            shown.entities.clear();
            shown.spinning.clear();
            shown.texts.clear();
            leftovers(at, m.id, false);
            for (int i = 0; i < texts.size(); i++) {
                shown.texts.add("");
            }
            shown.at = at;
            shown.look = look;
            shown.turn = m.turn;
            shown.block = null;
            if (look == Mine.Look.LINES) {
                for (int i = 0; i < texts.size(); i++) {
                    ArmorStand a = (ArmorStand) at.getWorld().spawnEntity(at.clone().add(0, (texts.size() - 1 - i) * LINE, 0), EntityType.ARMOR_STAND);
                    a.setVisible(false);
                    a.setMarker(true);
                    a.setGravity(false);
                    mark(a, m, shown);
                }
            } else {
                panel(m, shown, at, texts.size());
            }
        }
        if (look != Mine.Look.LINES) {
            if (!texts.equals(shown.texts)) {
                for (Entity e : shown.entities) {
                    if (e.getType() == Panels.TEXT) {
                        Panels.text(e, String.join("\n", texts));
                    }
                }
                shown.texts.clear();
                shown.texts.addAll(texts);
            }
            BlockData block = look == Mine.Look.CUBE ? block(m) : null;
            if (block != null && !block.equals(shown.block)) {
                for (Entity e : shown.entities) {
                    if (e.getType() == Panels.BLOCK) {
                        Panels.block(e, block, CUBE);
                    }
                }
                shown.block = block;
            }
            return;
        }
        for (int i = 0; i < texts.size(); i++) {
            if (!texts.get(i).equals(shown.texts.get(i))) {
                shown.entities.get(i).setCustomName(texts.get(i));
                shown.entities.get(i).setCustomNameVisible(!texts.get(i).isEmpty());
                shown.texts.set(i, texts.get(i));
            }
        }
    }

    private void mark(Entity e, Mine m, Shown shown) {
        e.setInvulnerable(true);
        e.setPersistent(false);
        e.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id);
        shown.entities.add(e);
    }

    /** The front of a display is all there is to see, so a panel that does not follow the player needs a second one behind it. */
    private void panel(Mine m, Shown shown, Location at, int lines) {
        boolean follow = m.turn == Mine.Turn.FOLLOW;
        Color background = Panels.color(plugin.getConfig().getString("hologram.background", "#B0101820"));
        Location front = at.clone();
        front.setPitch(0);
        front.setYaw(at.getYaw() + 180); // saved as the view of the admin, the panel looks back at them
        for (int side = 0; side < (follow ? 1 : 2); side++) {
            Location to = front.clone();
            to.setYaw(front.getYaw() + side * 180);
            Entity e = at.getWorld().spawnEntity(to, Panels.TEXT);
            e.setRotation(to.getYaw(), 0);
            Panels.look(e, follow, background);
            mark(e, m, shown);
            if (m.turn == Mine.Turn.SPIN) {
                shown.spinning.add(e);
            }
        }
        if (m.look == Mine.Look.CUBE) {
            Entity e = at.getWorld().spawnEntity(front.clone().add(0, lines * 0.25 + 0.3, 0), Panels.BLOCK);
            e.setRotation(front.getYaw(), 0);
            Panels.look(e, false, background);
            mark(e, m, shown);
            if (m.turn != Mine.Turn.STATIC) {
                shown.spinning.add(e);
            }
        }
    }

    /** The block the current type is known by. */
    private BlockData block(Mine m) {
        MineType t = plugin.store().type(m.current);
        if (t != null) {
            Material icon = plugin.icons().type(t).getType();
            if (icon.isBlock() && icon.isSolid()) {
                return icon.createBlockData();
            }
            for (String key : t.blocks.keySet()) {
                BlockData d = MineType.parse(key);
                if (d != null && d.getMaterial().isSolid()) {
                    return d;
                }
            }
        }
        return Material.STONE.createBlockData();
    }

    /** Every Panels.STEP ticks. */
    public void spin() {
        if (plugin.getServer().getOnlinePlayers().isEmpty()) {
            return;
        }
        angle = (float) ((angle + 18D * Panels.STEP / Math.max(1D, plugin.getConfig().getDouble("hologram.spin-seconds", 12))) % 360D);
        for (Shown shown : holograms.values()) {
            for (int i = 0; i < shown.spinning.size(); i++) {
                Entity e = shown.spinning.get(i);
                float yaw = angle + (e.getType() == Panels.TEXT ? i * 180 : 0);
                plugin.sched().entity(e, () -> {
                    if (e.isValid()) {
                        e.setRotation(yaw, 0);
                    }
                });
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
        leftovers(at, m.id, true);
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

    private void leftovers(Location at, String id, boolean villager) {
        for (Entity e : at.getWorld().getNearbyEntities(at, 2, 8, 2)) {
            if (e instanceof Villager == villager && id.equals(e.getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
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
            shown.entities.forEach(this::remove);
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
