package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.brand.Brand;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Ambient;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.entity.WaterMob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The settings that the server has no switch for. */
final class Keeper implements Listener {

    /** Everything that comes by itself; what somebody has made on purpose stays. */
    private static final Set<String> ALONE = new HashSet<>(Arrays.asList("NATURAL", "CHUNK_GEN", "JOCKEY", "MOUNT", "SPAWNER", "TRIAL_SPAWNER", "REINFORCEMENTS", "PATROL", "RAID",
            "VILLAGE_INVASION", "NETHER_PORTAL", "TRAP", "LIGHTNING", "SILVERFISH_BLOCK", "DEFAULT", "OCELOT_BABY"));

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    /** On a player who may fly only because of the world he is in. */
    private final NamespacedKey wings;
    /** On a player in a world with a game mode of its own: the one he had. */
    private final NamespacedKey modeBefore;
    /** Folia: the world he was in when we looked last. */
    private final Map<UUID, String> seen = new ConcurrentHashMap<>();

    Keeper(WorldsModule worlds, StartyFyPlugin plugin) {
        this.worlds = worlds;
        this.plugin = plugin;
        wings = Brand.key("world_wings");
        modeBefore = Brand.key("world_mode_before");
    }

    @EventHandler
    public void onLoad(WorldLoadEvent event) {
        Realm r = worlds.of(event.getWorld());
        plugin.sched().global(() -> worlds.apply(r));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (!ALONE.contains(event.getSpawnReason().name())) {
            return;
        }
        Realm r = worlds.of(event.getLocation().getWorld());
        if (r == null || !r.off(Setting.ANIMALS) && !r.off(Setting.MONSTERS)) {
            return;
        }
        Entity e = event.getEntity();
        boolean hoglin = e.getType().name().equals("HOGLIN"); // counts as an animal for the server
        boolean animal = !hoglin && (e instanceof Animals || e instanceof WaterMob || e instanceof Ambient);
        boolean monster = e instanceof Monster || e instanceof Slime || e instanceof Flying || e instanceof Boss || hoglin || e.getType().name().equals("SHULKER");
        if (animal && r.off(Setting.ANIMALS) || monster && r.off(Setting.MONSTERS)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        Realm r = worlds.of(event.getEntity().getWorld());
        if (r != null && r.off(Setting.HUNGER) && event.getFoodLevel() < ((Player) event.getEntity()).getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    /** Other ways into a world than our own command. Folia has no such event for most of them. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || to.getWorld() == null || to.getWorld() == event.getFrom().getWorld() || !plugin.logins().passed(event.getPlayer())) {
            return;
        }
        Realm r = worlds.of(to.getWorld());
        String no = r == null ? null : worlds.closed(event.getPlayer(), r);
        if (no != null) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), no, "world", r.alias());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Realm r = worlds.of(event.getPlayer().getWorld());
        String name = r == null || event.isBedSpawn() || event.isAnchorSpawn() ? null : r.get(Setting.RESPAWN);
        Realm to = name == null ? null : worlds.get(name);
        World w = to == null ? null : worlds.world(to);
        if (w != null) {
            event.setRespawnLocation(worlds.spawn(to));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onWorld(PlayerChangedWorldEvent event) {
        plugin.sched().entity(event.getPlayer(), () -> dress(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onReady(PlayerReadyEvent event) {
        plugin.sched().entity(event.getPlayer(), () -> dress(event.getPlayer()));
    }

    /** Folia tells nobody when a player changes the world. On his thread. */
    void look(Player p) {
        String now = p.getWorld().getName();
        if (plugin.logins().passed(p) && worlds.groups().settle(p) && !now.equals(seen.put(p.getUniqueId(), now))) {
            dress(p);
        }
    }

    /** His game mode without the one a world has put on him. */
    GameMode ownMode(Player p) {
        String before = p.getPersistentDataContainer().get(modeBefore, PersistentDataType.STRING);
        return before == null ? p.getGameMode() : GameMode.valueOf(before);
    }

    /** He has got the things and the mode of another group: what was noted for the old one is over. */
    void forget(Player p) {
        PersistentDataContainer own = p.getPersistentDataContainer();
        own.remove(modeBefore);
        if (own.has(wings, PersistentDataType.BYTE)) {
            own.remove(wings);
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        seen.remove(event.getPlayer().getUniqueId());
    }

    /** Game mode and wings of the world he is in. On his thread. */
    void dress(Player p) {
        Realm r = worlds.of(p.getWorld());
        if (r == null || !plugin.logins().passed(p) || !worlds.groups().settle(p)) {
            return;
        }
        PersistentDataContainer own = p.getPersistentDataContainer(); // goes with his file: a quit or a crash in that world changes nothing
        String mode = r.get(Setting.MODE);
        String before = own.get(modeBefore, PersistentDataType.STRING);
        if (mode != null && !p.hasPermission("startyfy.worlds.mode")) {
            GameMode m = GameMode.valueOf(mode.toUpperCase(Locale.ROOT));
            if (before == null) {
                own.set(modeBefore, PersistentDataType.STRING, p.getGameMode().name());
            }
            if (p.getGameMode() != m) {
                p.setGameMode(m);
            }
        } else if (before != null) {
            own.remove(modeBefore);
            p.setGameMode(GameMode.valueOf(before));
        }
        boolean wingless = p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
        boolean given = own.has(wings, PersistentDataType.BYTE);
        if (r.on(Setting.FLIGHT)) {
            if (wingless && !p.getAllowFlight()) {
                p.setAllowFlight(true);
                own.set(wings, PersistentDataType.BYTE, (byte) 1);
            }
        } else if (given || r.off(Setting.FLIGHT) && !p.hasPermission("startyfy.worlds.fly")) {
            own.remove(wings);
            if (wingless) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        }
    }
}
