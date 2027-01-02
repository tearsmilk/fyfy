package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.regex.Pattern;

/** Texts that hang in the air. */
public final class HoloModule extends Module implements Listener {

    static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");

    private final Map<String, Stage> stages = new ConcurrentSkipListMap<>();
    private final Map<UUID, Long> clicked = new ConcurrentHashMap<>();
    private DataFile file;
    private boolean started;
    volatile int range;

    public HoloModule(StartyFyPlugin plugin) {
        super(plugin, "holo", "DecentHolograms", "HolographicDisplays", "FancyHolograms", "CMI");
    }

    @Override
    protected void reload(Problems problems) {
        range = Math.max(5, Math.min(128, conf().getInt("range")));
        if (started) {
            read(); // the owner may have edited the file by hand
        }
    }

    @Override
    protected void enable() {
        file = new DataFile(plugin, "holo", this::write);
        started = true;
        read();
        listen(this);
        every(10L, this::look);
        new HoloCommands(this, plugin).register();
    }

    @Override
    protected void disable() {
        started = false;
        for (Stage s : stages.values()) {
            if (plugin.isEnabled() && plugin.sched().isFolia()) {
                s.close();
            } else {
                s.closeNow();
            }
        }
        stages.clear();
        clicked.clear();
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases);
    }

    private void look() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (!on()) {
                    return;
                }
                Location l = p.getLocation();
                boolean in = plugin.logins().passed(p);
                for (Stage s : stages.values()) {
                    int r = s.holo.range > 0 ? s.holo.range : range;
                    s.look(p, in && s.holo.far(l) <= (double) r * r && (s.holo.permission.isEmpty() || p.hasPermission(s.holo.permission)));
                }
            });
        }
    }

    // ---------------------------------------------------------------- what there is

    Holo get(String name) {
        Stage s = stages.get(name.toLowerCase(Locale.ROOT));
        return s == null ? null : s.holo;
    }

    Collection<String> names() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        stages.values().forEach(s -> out.add(s.holo.name));
        return out;
    }

    void add(Holo h) {
        Stage old = stages.put(h.name.toLowerCase(Locale.ROOT), new Stage(plugin, h));
        if (old != null) {
            old.close();
        }
        save();
    }

    void remove(Holo h) {
        Stage s = stages.remove(h.name.toLowerCase(Locale.ROOT));
        if (s != null) {
            s.close();
        }
        save();
    }

    void save() {
        file.save();
    }

    private YamlConfiguration write() {
        YamlConfiguration y = new YamlConfiguration();
        for (Stage s : stages.values()) {
            s.holo.write(y.createSection(s.holo.name));
        }
        return y;
    }

    private void read() {
        YamlConfiguration y = file.read();
        Map<String, Holo> next = new TreeMap<>();
        for (String k : y.getKeys(false)) {
            ConfigurationSection s = y.getConfigurationSection(k);
            try {
                next.put(k.toLowerCase(Locale.ROOT), Holo.read(k, s));
            } catch (RuntimeException e) {
                plugin.getLogger().severe("data/holo.yml: hologram " + k + " cannot be read: " + e);
            }
        }
        for (Stage s : stages.values()) {
            s.close();
        }
        stages.clear();
        next.forEach((k, h) -> stages.put(k, new Stage(plugin, h)));
    }

    // ---------------------------------------------------------------- clicks

    private static NamespacedKey key(org.bukkit.plugin.Plugin plugin) {
        return Brand.key("holo");
    }

    static void mark(StartyFyPlugin plugin, Entity e, String name) {
        e.getPersistentDataContainer().set(key(plugin), PersistentDataType.STRING, name);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent event) {
        String name = event.getRightClicked().getPersistentDataContainer().get(key(plugin), PersistentDataType.STRING);
        if (name == null) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        Stage s = stages.get(name.toLowerCase(Locale.ROOT));
        if (event.getHand() != EquipmentSlot.HAND || s == null || !plugin.logins().passed(p)
                || !s.holo.permission.isEmpty() && !p.hasPermission(s.holo.permission)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = clicked.put(p.getUniqueId(), now); // one click comes as two events for some entities
        if (last != null && now - last < 300) {
            return;
        }
        s.next(p);
        click(plugin, p, s.holo.clicks());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickAt(PlayerInteractAtEntityEvent event) {
        onClick(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        if (event.getRightClicked().getPersistentDataContainer().has(key(plugin), PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(key(plugin), PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    /** Before 1.19.4 an item line is a real item on an invisible seat. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHopper(InventoryPickupItemEvent event) {
        if (event.getItem().getPickupDelay() > 30_000 && event.getItem().isInsideVehicle()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clicked.remove(event.getPlayer().getUniqueId());
        stages.values().forEach(s -> s.leave(event.getPlayer().getUniqueId()));
    }

    /** On a server without licences somebody may call himself "@a". */
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_.*-]{1,32}");

    /** "console: give {player} ..." or "player: spawn" (also without a word in front); on the thread of the player. */
    public static void click(StartyFyPlugin plugin, Player p, List<String> commands) {
        for (String line : commands) {
            boolean console = line.toLowerCase(Locale.ROOT).startsWith("console:");
            String c = console || line.toLowerCase(Locale.ROOT).startsWith("player:") ? line.substring(line.indexOf(':') + 1).trim() : line.trim();
            c = (c.startsWith("/") && !c.startsWith("//") ? c.substring(1) : c).replace("{player}", p.getName());
            String command = c;
            if (console && !SAFE_NAME.matcher(p.getName()).matches()) {
                plugin.getLogger().warning("Not run for the player " + p.getName() + ": the name could change the command");
            } else if (console) {
                plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
            } else if (c.toLowerCase(Locale.ROOT).startsWith("say:")) {
                p.sendMessage(Messages.format(p, c.substring(4).trim()));
            } else {
                p.performCommand(c);
            }
        }
    }
}
