package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.ClaimEnterEvent;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.event.Cancellable;
import org.bukkit.entity.EnderPearl;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Coming and going: the flag entry, greetings, the stick that tells whose land it is, and borders on request. */
final class Visits implements Listener {

    private static final class Border {
        final Claim claim;
        int left;

        Border(Claim claim, int seconds) {
            this.claim = claim;
            this.left = seconds;
        }
    }

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    /** Name of the claim a player is in; no entry = free land. */
    private final Map<UUID, Claim> in = new ConcurrentHashMap<>();
    private final Map<UUID, Location> last = new ConcurrentHashMap<>();
    private final Map<UUID, Border> borders = new ConcurrentHashMap<>();

    Visits(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- entry

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location a = event.getFrom();
        Location b = event.getTo();
        if (event instanceof PlayerTeleportEvent || b == null || a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()) {
            return;
        }
        Player p = event.getPlayer();
        if (!mayGo(p, a, b)) {
            Location back = a.clone();
            claims.refuse(event, () -> event.isCancelled() || back.equals(event.getTo()), p, claims.at(b));
            back.setYaw(b.getYaw());
            back.setPitch(b.getPitch());
            event.setTo(back);
            return;
        }
        changed(p, claims.at(b));
    }

    /** Who is inside already may walk around and leave. */
    private boolean mayGo(Player p, Location a, Location b) {
        Claim to = claims.at(b);
        return to == null || a.getWorld() == b.getWorld() && claims.at(a) == to || claims.may(p, Flag.ENTRY, b);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        String cause = event.getCause().name();
        boolean thrown = cause.equals("ENDER_PEARL") || cause.equals("CHORUS_FRUIT") || cause.equals("CONSUMABLE_EFFECT");
        if (!mayGo(p, event.getFrom(), to) || thrown && !claims.may(p, Flag.PEARLS, to)) {
            claims.refuse(event, p, claims.at(to));
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onArrived(PlayerTeleportEvent event) {
        if (event.getTo() != null && event.getTo().getWorld() != null) {
            changed(event.getPlayer(), claims.at(event.getTo()));
        }
    }

    /** Folia tells nobody about teleports, so there the places of the players are compared twice a second. */
    void watch() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (p.isDead()) {
                    last.remove(p.getUniqueId()); // he comes back wherever his bed is
                    return;
                }
                Location now = p.getLocation();
                Location before = last.get(p.getUniqueId());
                Claim c = claims.at(now);
                if (before != null && c != in.get(p.getUniqueId())) {
                    if (!mayGo(p, before, now)) {
                        claims.refuse(p, c);
                        p.leaveVehicle();
                        Compat.teleport(p, before);
                        return;
                    }
                    changed(p, c);
                }
                last.put(p.getUniqueId(), now);
            });
        }
    }

    /** The same for pearls: they are stopped where they land. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPearl(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof EnderPearl) || !(event.getEntity().getShooter() instanceof Player) || !plugin.sched().isFolia()) {
            return;
        }
        Player p = (Player) event.getEntity().getShooter();
        Location to = event.getEntity().getLocation();
        if (claims.may(p, Flag.PEARLS, to) && claims.may(p, Flag.ENTRY, to)) {
            return;
        }
        plugin.sched().entity(p, () -> claims.refuse(p, claims.at(to)));
        if (event instanceof Cancellable) {
            ((Cancellable) event).setCancelled(true);
        }
        event.getEntity().remove();
    }

    @EventHandler
    public void onVehicle(VehicleMoveEvent event) {
        Location a = event.getFrom();
        Location b = event.getTo();
        if (a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ() || event.getVehicle().getPassengers().isEmpty()) {
            return;
        }
        for (Entity e : new ArrayList<>(event.getVehicle().getPassengers())) {
            if (!(e instanceof Player)) {
                continue;
            }
            Player p = (Player) e;
            if (mayGo(p, a, b)) {
                changed(p, claims.at(b));
            } else {
                claims.refuse(p, claims.at(b));
                p.leaveVehicle();
                Location back = a.clone();
                back.setYaw(p.getLocation().getYaw());
                back.setPitch(p.getLocation().getPitch());
                plugin.sched().entity(p, () -> Compat.teleport(p, back));
            }
        }
    }

    @EventHandler
    public void onReady(PlayerReadyEvent event) {
        claims.seen(event.getPlayer());
        changed(event.getPlayer(), claims.at(event.getPlayer().getLocation()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        in.remove(event.getPlayer().getUniqueId());
        last.remove(event.getPlayer().getUniqueId());
        borders.remove(event.getPlayer().getUniqueId());
        spoke.remove(event.getPlayer().getUniqueId());
        claims.forget(event.getPlayer());
    }

    private void changed(Player p, Claim now) {
        if (!plugin.logins().passed(p)) {
            return;
        }
        Claim old = now == null ? in.remove(p.getUniqueId()) : in.put(p.getUniqueId(), now);
        if (old == now || old != null && now != null && (old.name.equals(now.name) || ClaimsModule.sameGroup(old, now))) {
            return; // a group of merged claims is one territory
        }
        if (old != null) {
            say(p, old, Flag.FAREWELL);
            territory(p, old, "claims.left");
        }
        if (now != null) {
            say(p, now, Flag.GREETING);
            territory(p, now, "claims.entered");
            if (claims.boosts != null) {
                claims.boosts.entered(p, now);
            }
            plugin.sched().entity(p, () -> {
                if (claims.boosts != null) {
                    claims.boosts.apply(p);
                }
            });
        } else if (claims.boosts != null) {
            plugin.sched().entity(p, () -> claims.boosts.apply(p));
        }
        Bukkit.getPluginManager().callEvent(new ClaimEnterEvent(p, ClaimsModule.info(old), ClaimsModule.info(now)));
    }

    /** When each word about somebody's land was last said to a player: along a border it is said once in a while, not at every step. */
    private final Map<UUID, Map<String, Long>> spoke = new ConcurrentHashMap<>();
    private static final long QUIET = 5000;

    /** "You entered / left the land of ..." for land that is not his own. */
    private void territory(Player p, Claim c, String key) {
        if (c.owners().isEmpty() || c.has(p.getUniqueId()) || ClaimsModule.GLOBAL.equals(c.name)) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, Long> his = spoke.computeIfAbsent(p.getUniqueId(), k -> new ConcurrentHashMap<>());
        Long before = his.get(key + "|" + c.name);
        if (before != null && now - before < QUIET) {
            return;
        }
        his.put(key + "|" + c.name, now);
        plugin.messages().send(p, key, "owner", Messages.literal(claims.owners(c)), "claim", c.name);
    }

    /** What an owner has typed is shown as typed: no colours of the admin, no placeholders. */
    private void say(Player p, Claim c, Flag f) {
        String text = c.flag(f);
        if (text != null && !text.isEmpty()) {
            Compat.actionBar(p, plugin.messages().line(p, "claims." + f.id, "text", Messages.literal(text), "claim", c.name));
        }
    }

    // ---------------------------------------------------------------- the stick

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStick(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        Material stick = claims.stick;
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK || stick == null || event.getItem() == null
                || event.getItem().getType() != stick || event.getItem().hasItemMeta() || !plugin.logins().passed(p)) {
            return;
        }
        Claim c = claims.at(event.getClickedBlock());
        if (c == null) {
            plugin.messages().send(p, "claims.nobody-here");
        } else {
            info(p, c);
            show(p, c);
        }
    }

    void info(org.bukkit.command.CommandSender to, Claim c) {
        Messages m = plugin.messages();
        m.send(to, "claims.info-title", "claim", c.name);
        for (String line : m.rawList("claims.info")) {
            to.sendMessage(Messages.format(null, line, claims.values(c)));
        }
    }

    // ---------------------------------------------------------------- borders

    void show(Player p, Claim c) {
        borders.put(p.getUniqueId(), new Border(c, 15));
        plugin.sched().entity(p, () -> draw(p, c));
    }

    void showBorders() {
        borders.forEach((id, b) -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || --b.left <= 0) {
                borders.remove(id, b);
            } else {
                plugin.sched().entity(p, () -> draw(p, b.claim));
            }
        });
    }

    private void draw(Player p, Claim c) {
        if (p.getWorld().getName().equals(c.world)) {
            claims.selections().outline(p, c.box, c.has(p.getUniqueId()) ? Color.LIME : Color.RED);
        }
    }
}
