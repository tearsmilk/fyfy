package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Clicks;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryInteractEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Spawn, warps, homes, teleports, game modes, money, kits and small commands. */
public final class BaseModule extends Module implements Listener {

    private Cooldowns cooldowns;
    private Travels travels;
    private Homes homes;
    private Warps warps;
    private Kits kits;
    private Calls calls;
    private Letters letters;
    private VaultBridge vault;
    private DataFile spawnFile;
    private final Money money;
    private volatile String spawn;
    private final NamespacedKey fresh;
    private final NamespacedKey fly;
    final Set<UUID> gods = ConcurrentHashMap.newKeySet();
    volatile int homesDefault;
    volatile boolean homeBed;
    volatile int callSeconds;
    volatile double near;
    volatile double payMin;
    private volatile boolean spawnFirst;
    private volatile boolean spawnJoin;
    private volatile boolean spawnDeath;
    private volatile String firstKit;

    public BaseModule(StartyFyPlugin plugin) {
        super(plugin, "base", "Essentials", "CMI", "SunLight");
        money = new Money(plugin);
        fresh = Brand.key("fresh");
        fly = Brand.key("fly");
    }

    Cooldowns cooldowns() {
        return cooldowns;
    }

    Travels travels() {
        return travels;
    }

    Money money() {
        return money;
    }

    NamespacedKey flyKey() {
        return fly;
    }

    @Override
    protected void reload(Problems problems) {
        YamlConfiguration c = conf();
        homesDefault = Math.max(0, c.getInt("homes.default"));
        homeBed = c.getBoolean("homes.bed");
        callSeconds = Math.max(5, c.getInt("tpa-seconds"));
        near = Math.max(1, c.getDouble("near-blocks"));
        payMin = Math.max(0.01, c.getDouble("pay-min"));
        spawnFirst = c.getBoolean("spawn.first-join");
        spawnJoin = c.getBoolean("spawn.every-join");
        spawnDeath = c.getBoolean("spawn.after-death");
        firstKit = c.getString("first-join-kit");
        if (on()) {
            apply();
        }
    }

    private void apply() {
        travels.wait = Math.max(0, conf().getInt("teleport.wait-seconds"));
        travels.combat = Math.max(0, conf().getInt("teleport.combat-seconds"));
        travels.backOnDeath = conf().getBoolean("teleport.back-after-death");
        kits.load(conf().getConfigurationSection("kits"));
    }

    @Override
    protected void enable() {
        try {
            cooldowns = new Cooldowns(plugin);
            homes = new Homes(plugin, this);
            letters = new Letters(plugin, this);
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        travels = new Travels(plugin);
        warps = new Warps(plugin, this);
        kits = new Kits(plugin, this);
        calls = new Calls(plugin, this);
        spawnFile = new DataFile(plugin, "spawn", () -> {
            YamlConfiguration y = new YamlConfiguration();
            y.set("spawn", spawn);
            return y;
        });
        spawn = spawnFile.read().getString("spawn");
        apply();
        identity("homes", homes::move);
        identity("cooldowns", cooldowns::move);
        identity("back", travels::move);
        identity("letters", letters::move);
        listen(this);
        listen(travels);
        plugin.travel(travels);
        plugin.warps(id -> warps.place(id));
        plugin.spawn(() -> Spot.read(spawn));
        plugin.ignores(letters::ignores);

        command("spawn").everyone().run((s, a) -> {
            Player p = a.length > 0 && s.hasPermission("startyfy.spawn.others") ? online(s, a[0]) : s instanceof Player ? (Player) s : null;
            if (p != null && p != s) {
                plugin.sched().with(p, () -> travels.move(p, plugin.spawn(), null, () -> { }));
                plugin.messages().send(s, "spawn.sent", "player", p.getName());
            } else if (p != null) {
                plugin.travel().go(p, plugin.spawn(), () -> plugin.messages().send(p, "spawn.here"));
            } else if (a.length == 0) {
                throw new me.tearsmilk.startyfy.command.Commands.Usage();
            }
        }).complete((s, a) -> a.length == 1 && s.hasPermission("startyfy.spawn.others") ? null : java.util.Collections.emptyList());
        command("setspawn").player((p, a) -> {
            spawn = Spot.write(p.getLocation());
            spawnFile.save();
            Location l = p.getLocation();
            plugin.sched().global(() -> l.getWorld().setSpawnLocation(l.getBlockX(), l.getBlockY(), l.getBlockZ()));
            plugin.messages().send(p, "spawn.set");
        });
        command("back").everyone().player((p, a) -> {
            Location to = travels.back(p.getUniqueId());
            if (to == null) {
                plugin.messages().send(p, "travel.no-back");
            } else {
                plugin.travel().go(p, to, () -> plugin.messages().send(p, "travel.back"));
            }
        });
        command("home", "h").everyone().player(homes::go).complete(homes::words);
        command("homes").everyone().player(homes::menu).complete((s, a) -> a.length == 1 && s.hasPermission(Homes.OTHERS) ? null : java.util.Collections.emptyList());
        command("sethome").everyone().player(homes::set).complete(homes::words);
        command("delhome").everyone().player(homes::delete).complete(homes::words);
        command("warp").everyone().run(warps::command).complete((s, a) -> a.length == 2 && s.hasPermission("startyfy.warp.others") ? null : warps.words(s, a));
        command("warps").perm("startyfy.warp").everyone().player((p, a) -> warps.menu(p, 0));
        command("setwarp").min(1).player(warps::set);
        command("delwarp").perm("startyfy.setwarp").min(1).run(warps::delete).complete(warps::words);
        command("editwarp").perm("startyfy.setwarp").min(3).run(warps::edit).complete(warps::editWords);
        command("kit", "kits").everyone().run(kits::command).complete(kits::words);
        command("tpa", "call").everyone().min(1).player((p, a) -> calls.ask(p, a, false)).complete(BaseModule::people);
        command("tpahere").everyone().min(1).player((p, a) -> calls.ask(p, a, true)).complete(BaseModule::people);
        command("tpaccept", "tpyes").perm("startyfy.tpa").everyone().player(calls::accept);
        command("tpdeny", "tpno").perm("startyfy.tpa").everyone().player(calls::deny);
        command("tptoggle").perm("startyfy.tpa").everyone().player((p, a) -> calls.toggle(p));
        command("msg", "m", "w", "tell", "whisper").everyone().min(2).run(letters::write).complete(BaseModule::people);
        command("reply", "r").perm("startyfy.msg").everyone().min(1).run(letters::reply);
        command("ignore").everyone().player(letters::ignore).complete(BaseModule::people);
        new BaseCommands(plugin, this).add(this::command);

        if (plugin.getConfig().getBoolean("economy.builtin.give-to-vault")) {
            vault = new VaultBridge(plugin);
            vault.open();
        }
        plugin.placeholders().add("base", (p, rest) -> {
            switch (rest) {
                case "homes":
                    return p == null ? "" : String.valueOf(homes.count(p.getUniqueId()));
                case "warps":
                    return String.valueOf(warps.count());
                case "balance":
                    return p == null ? "" : String.valueOf(money.balance(p));
                case "balance_text":
                    return p == null ? "" : money.show(money.balance(p));
                case "god":
                    return p != null && gods.contains(p.getUniqueId()) ? "yes" : "no";
                default:
                    return null;
            }
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> letters.load(p));
        }
    }

    @Override
    protected void disable() {
        plugin.travel(null);
        plugin.warps(null);
        plugin.spawn(null);
        plugin.ignores(null);
        if (travels != null) {
            travels.stop();
        }
        if (vault != null) {
            vault.close();
            vault = null;
        }
        gods.clear();
    }

    static java.util.Collection<String> people(CommandSender s, String[] args) {
        return args.length == 1 ? null : java.util.Collections.emptyList();
    }

    /** The player with this name, or null and a message. Hidden ones are not betrayed. */
    Player online(CommandSender s, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) {
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o.getName().equalsIgnoreCase(name)) {
                    p = o;
                }
            }
        }
        if (p == null || s instanceof Player && s != p && !((Player) s).canSee(p)) {
            plugin.messages().send(s, "command.no-player", "player", Messages.literal(name));
            return null;
        }
        return p;
    }

    /** Somebody who has played here, or null. */
    OfflinePlayer known(String name) {
        return plugin.names().find(name);
    }

    // ---------------------------------------------------------------- events

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        letters.load(p);
        if (!p.hasPlayedBefore()) { // it is remembered with him, he may leave before he has registered
            p.getPersistentDataContainer().set(fresh, PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler
    public void onReady(PlayerReadyEvent event) {
        Player p = event.getPlayer();
        boolean first = p.getPersistentDataContainer().has(fresh, PersistentDataType.BYTE);
        p.getPersistentDataContainer().remove(fresh);
        if (first) {
            kits.first(p, firstKit);
        }
        if (spawn != null && (first && spawnFirst || spawnJoin)) {
            Location to = plugin.spawn();
            plugin.sched().entity(p, () -> travels.move(p, to, null, () -> { }));
        }
        fly(p);
        if (spawn == null && p.hasPermission("startyfy.setspawn")) {
            plugin.messages().send(p, "spawn.hint");
            Clicks.send(p, Clicks.part(plugin.messages().get("spawn.hint-button"), "?/setspawn", plugin.messages().get("spawn.hint-hover")));
        }
    }

    /** A flight that was switched on stays on after a new life, another world and another visit. */
    private void fly(Player p) {
        if (p.getPersistentDataContainer().has(fly, PersistentDataType.BYTE)) {
            if (p.hasPermission("startyfy.fly")) {
                p.setAllowFlight(true);
                if (!p.isOnGround() && p.getLocation().subtract(0, 1.5, 0).getBlock().isPassable()) {
                    p.setFlying(true);
                }
            } else {
                p.getPersistentDataContainer().remove(fly);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        plugin.sched().entity(event.getPlayer(), () -> fly(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent event) {
        if (event.getNewGameMode() == GameMode.SURVIVAL || event.getNewGameMode() == GameMode.ADVENTURE) {
            plugin.sched().entity(event.getPlayer(), () -> fly(event.getPlayer()));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        gods.remove(id);
        calls.left(id);
        letters.left(id);
    }

    /** Servers with regions do not send this event, see onDeath. */
    @EventHandler(priority = EventPriority.LOW)
    public void onRespawn(PlayerRespawnEvent event) {
        if (spawnDeath && spawn != null && !event.isBedSpawn() && !event.isAnchorSpawn()) {
            event.setRespawnLocation(plugin.spawn());
        }
        plugin.sched().entity(event.getPlayer(), () -> fly(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        if (!plugin.sched().isFolia()) {
            return;
        }
        Runnable[] stop = new Runnable[1];
        stop[0] = plugin.sched().entityTimer(p, () -> {
            if (!p.isDead()) {
                stop[0].run();
                fly(p);
                if (spawnDeath && spawn != null && p.getBedSpawnLocation() == null) {
                    me.tearsmilk.startyfy.util.Compat.teleport(p, plugin.spawn());
                }
            }
        }, 2L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (gods.contains(event.getEntity().getUniqueId()) && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
            event.getEntity().setFireTicks(0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (gods.contains(event.getEntity().getUniqueId()) && event.getFoodLevel() < event.getEntity().getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        foreign(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        foreign(event);
    }

    /** Things of another player (/invsee): only with the right, and never from the thread of another region. */
    private void foreign(InventoryInteractEvent event) {
        Inventory top = event.getView().getTopInventory();
        HumanEntity me = event.getWhoClicked();
        if (top.getHolder() instanceof Player && top.getHolder() != me) {
            Player owner = (Player) top.getHolder();
            if (!me.hasPermission("startyfy.invsee.edit")) {
                event.setCancelled(true);
            } else if (!owner.isOnline() || !plugin.sched().owns(owner)) {
                event.setCancelled(true);
                plugin.sched().entity(me, me::closeInventory);
            }
        }
    }
}
