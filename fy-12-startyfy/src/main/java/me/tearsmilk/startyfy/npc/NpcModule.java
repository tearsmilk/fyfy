package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.holo.HoloModule;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;

/** People and animals that stand where the owner has put them and do something on a click. */
public final class NpcModule extends Module implements Listener {

    private final Map<String, NpcStage> stages = new ConcurrentSkipListMap<>();
    private final Map<UUID, Long> clicked = new ConcurrentHashMap<>();
    /** "player npc" -> when he may click again */
    private final Map<String, Long> waits = new ConcurrentHashMap<>();
    private DataFile file;
    private boolean started;
    private volatile int range;

    public NpcModule(StartyFyPlugin plugin) {
        super(plugin, "npc", "Citizens", "FancyNpcs", "ZNPCsPlus");
    }

    @Override
    protected void reload(Problems problems) {
        range = Math.max(8, Math.min(96, conf().getInt("range")));
        if (started) {
            read();
        }
    }

    @Override
    protected void enable() {
        file = new DataFile(plugin, "npc", this::write);
        started = true;
        read();
        listen(this);
        every(10L, () -> players(p -> {
            Location l = p.getLocation();
            boolean in = plugin.logins().passed(p);
            stages.values().forEach(s -> s.look(p, in && s.npc.far(l) <= (double) range * range));
        }));
        every(4L, () -> {
            if (!stages.isEmpty()) {
                players(p -> stages.values().forEach(s -> s.turn(p)));
                stages.values().forEach(NpcStage::turnBody);
            }
        });
        identity("npc", (from, to) -> move(waits, from, to));
        new NpcCommands(this, plugin).register();
    }

    private void players(java.util.function.Consumer<Player> code) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (on()) {
                    code.accept(p);
                }
            });
        }
    }

    @Override
    protected void disable() {
        started = false;
        for (NpcStage s : stages.values()) {
            if (plugin.isEnabled() && plugin.sched().isFolia()) {
                s.close();
            } else {
                s.closeNow();
            }
        }
        stages.clear();
        clicked.clear();
        waits.clear();
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases);
    }

    Npc get(String name) {
        NpcStage s = stages.get(name.toLowerCase(Locale.ROOT));
        return s == null ? null : s.npc;
    }

    Collection<String> names() {
        List<String> out = new ArrayList<>();
        stages.values().forEach(s -> out.add(s.npc.name));
        return out;
    }

    /** Puts it into the world, new or changed. */
    void add(Npc n) {
        NpcStage old = stages.put(n.name.toLowerCase(Locale.ROOT), new NpcStage(plugin, n));
        if (old != null) {
            old.close();
        }
        file.save();
    }

    void remove(Npc n) {
        NpcStage s = stages.remove(n.name.toLowerCase(Locale.ROOT));
        if (s != null) {
            s.close();
        }
        file.save();
    }

    private YamlConfiguration write() {
        YamlConfiguration y = new YamlConfiguration();
        stages.values().forEach(s -> s.npc.write(y.createSection(s.npc.name)));
        return y;
    }

    private void read() {
        YamlConfiguration y = file.read();
        Map<String, Npc> next = new TreeMap<>();
        for (String k : y.getKeys(false)) {
            ConfigurationSection s = y.getConfigurationSection(k);
            try {
                next.put(k.toLowerCase(Locale.ROOT), Npc.read(k, s));
            } catch (RuntimeException e) {
                plugin.getLogger().severe("data/npc.yml: npc " + k + " cannot be read: " + e);
            }
        }
        stages.values().forEach(NpcStage::close);
        stages.clear();
        next.forEach((k, n) -> stages.put(k, new NpcStage(plugin, n)));
    }

    // ---------------------------------------------------------------- clicks

    private static NamespacedKey key(org.bukkit.plugin.Plugin plugin) {
        return Brand.key("npc");
    }

    static void mark(StartyFyPlugin plugin, Entity e, String name) {
        e.getPersistentDataContainer().set(key(plugin), PersistentDataType.STRING, name);
    }

    private String nameOf(Entity e) {
        return e == null ? null : e.getPersistentDataContainer().get(key(plugin), PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent event) {
        String name = nameOf(event.getRightClicked());
        if (name != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                click(event.getPlayer(), name);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickAt(PlayerInteractAtEntityEvent event) {
        onClick(event);
    }

    /** The time until somebody may click again goes with him. */
    static void move(Map<String, Long> waits, UUID from, UUID to) {
        for (String k : waits.keySet()) {
            if (k.startsWith(from + " ") && !from.equals(to)) {
                Long until = waits.remove(k);
                if (until != null) {
                    waits.put(to + k.substring(36), until);
                }
            }
        }
    }

    private void click(Player p, String name) {
        NpcStage s = stages.get(name.toLowerCase(Locale.ROOT));
        if (s == null || !plugin.logins().passed(p)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = clicked.put(p.getUniqueId(), now);
        if (last != null && now - last < 300 || s.npc.clicks.isEmpty()) {
            return;
        }
        Npc n = s.npc;
        if (!n.permission.isEmpty() && !p.hasPermission(n.permission)) {
            plugin.messages().send(p, "npc.no-permission");
            return;
        }
        String wait = p.getUniqueId() + " " + n.name;
        Long until = waits.get(wait);
        if (until != null && until > now) {
            plugin.messages().send(p, "npc.wait", "time", plugin.messages().time((until - now + 999) / 1000));
            return;
        }
        if (n.price > 0) {
            Economy eco = plugin.economy().resolve(null);
            if (eco == null || !eco.withdraw(p, n.price)) {
                plugin.messages().send(p, "npc.no-money", "price", plugin.messages().number(n.price));
                return;
            }
            plugin.messages().send(p, "npc.paid", "price", plugin.messages().number(n.price));
        }
        if (n.cooldown > 0) {
            waits.values().removeIf(t -> t < now);
            waits.put(wait, now + n.cooldown * 1000L);
        }
        HoloModule.click(plugin, p, n.clicks);
    }

    // ---------------------------------------------------------------- nothing happens to them

    private void guard(Cancellable event, Entity e) {
        if (nameOf(e) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent event) {
        String name = nameOf(event.getEntity());
        if (name != null) {
            event.setCancelled(true);
            if (event instanceof EntityDamageByEntityEvent && ((EntityDamageByEntityEvent) event).getDamager() instanceof Player) {
                click((Player) ((EntityDamageByEntityEvent) event).getDamager(), name);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBurn(EntityCombustEvent event) {
        guard(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(EntityPortalEvent event) {
        guard(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent event) {
        guard(event, event.getEntity());
        guard(event, event.getTarget());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTransform(EntityTransformEvent event) {
        guard(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLeash(PlayerLeashEntityEvent event) {
        guard(event, event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        guard(event, event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSeat(VehicleEnterEvent event) {
        guard(event, event.getEntered());
        guard(event, event.getVehicle());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreed(EntityBreedEvent event) {
        guard(event, event.getMother());
        guard(event, event.getFather());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFish(PlayerFishEvent event) {
        guard(event, event.getCaught());
    }

    // ---------------------------------------------------------------- players come and go

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clicked.remove(event.getPlayer().getUniqueId());
        stages.values().forEach(s -> s.forget(event.getPlayer()));
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        stages.values().forEach(s -> s.forget(event.getPlayer()));
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        stages.values().forEach(s -> s.forget(event.getPlayer()));
    }
}
