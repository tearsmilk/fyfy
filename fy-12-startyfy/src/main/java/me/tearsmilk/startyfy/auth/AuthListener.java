package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.net.Channels;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.plugin.RegisteredListener;

import java.util.Locale;
import java.util.function.Consumer;

/** Who may join, and nothing for those who have not logged in. */
final class AuthListener implements Listener {

    static final long SEAT_MILLIS = 15_000;

    private final StartyFyPlugin plugin;
    private final AuthModule auth;

    AuthListener(StartyFyPlugin plugin, AuthModule auth) {
        this.plugin = plugin;
        this.auth = auth;
    }

    private String text(String key, String... values) {
        return plugin.messages().get(key, values);
    }

    // ---------------------------------------------------------------- joining

    @EventHandler(priority = EventPriority.LOW)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        try {
            mayEnter(event);
        } catch (RuntimeException | LinkageError e) { // no check, no entry
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, text("gate.closed"));
            plugin.trouble("The check of " + event.getName(), e);
        }
    }

    private void mayEnter(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        String name = event.getName();
        String ip = Channels.ip(new java.net.InetSocketAddress(event.getAddress(), 0));
        if (plugin.licences().arriving(name, ip)) {
            return; // the owner: he may take the place of his own hanging connection
        }
        Account a = auth.accounts().get(name);
        String no = null;
        if (a == null && plugin.identities().unguarded(name, event.getUniqueId())) {
            plugin.getLogger().warning(name + " was turned away: the name is bound to a licence, has no account here, and the module premium, which checks licences, does not run. /auth reset " + name + " gives the name free.");
            no = text("identity.off", "name", name);
        } else if (a == null && !auth.goodName(name)) {
            no = text("auth.bad-name");
        } else if (a != null && !a.name.equals(name)) {
            no = text("auth.name-case", "name", a.name);
        } else {
            long locked = a == null ? 0 : auth.tries().locked(name.toLowerCase(Locale.ROOT), ip, owners(a, ip));
            if (a != null && !owners(a, ip)) {
                long idle = auth.tries().idle(name.toLowerCase(Locale.ROOT), ip);
                if (idle > locked) {
                    no = text("auth.sat", "time", plugin.messages().time(idle / 1000 + 1));
                }
            }
            if (no == null && locked > 0) {
                no = text("auth.locked", "time", plugin.messages().time(locked / 1000 + 1));
            }
            for (Visitor v : auth.visitors()) {
                if (no == null && v.name.equalsIgnoreCase(name)) {
                    if (mayReplace(v, a, name, ip)) {
                        v.replaced = true;
                    } else {
                        no = text("auth.online");
                    }
                }
            }
        }
        if (no != null) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, no);
        }
    }

    private static boolean owners(Account a, String ip) {
        return a != null && a.knows(ip);
    }

    /**
     * Only somebody who has not logged in can lose his place: at once to the address the owner used before, after some
     * seconds to anybody. So nobody can keep an owner with a new address out by sitting under his name, and nobody
     * from outside can disturb the owner at his usual address.
     */
    private static boolean mayReplace(Visitor v, Account a, String name, String ip) {
        if (v.passed || !v.name.equals(name)) {
            return false;
        }
        boolean sits = owners(a, v.ip);
        boolean comes = owners(a, ip);
        return comes && !sits || (comes || !sits) && System.currentTimeMillis() - v.since > SEAT_MILLIS;
    }

    /** A second connection that came past the check above at the same moment must not throw the first one out. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDuplicate(PlayerKickEvent event) {
        Visitor v = auth.visitor(event.getPlayer());
        if (v == null || !v.passed || !duplicate(event)) {
            return;
        }
        if (!plugin.licences().bound(v.name)) { // a second connection of a bound name has proved itself
            event.setCancelled(true);
        }
    }

    private static boolean duplicate(PlayerKickEvent event) {
        try {
            return String.valueOf(PlayerKickEvent.class.getMethod("getCause").invoke(event)).equals("DUPLICATE_LOGIN");
        } catch (ReflectiveOperationException e) {
            return event.getReason().contains("duplicate_login") || event.getReason().contains("logged in from another location");
        }
    }

    /** Servers before 1.20.2 join the second one right after the kick of the first; there it is refused here. */
    void old(Consumer<Listener> register) {
        try {
            Class.forName("net.minecraft.server.network.ServerConfigurationPacketListenerImpl");
        } catch (ClassNotFoundException e) {
            register.accept(new Listener() {
                @EventHandler(priority = EventPriority.LOWEST)
                public void onLogin(PlayerLoginEvent event) {
                    Visitor v = auth.visitor(event.getPlayer());
                    if (v != null && v.passed && !plugin.licences().bound(v.name)) {
                        event.disallow(PlayerLoginEvent.Result.KICK_OTHER, text("auth.online"));
                    }
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        try {
            auth.join(event.getPlayer(), false);
        } catch (RuntimeException | LinkageError e) {
            plugin.trouble("The arrival of " + event.getPlayer().getName(), e);
            plugin.sched().entityLater(event.getPlayer(), () -> event.getPlayer().kickPlayer(text("gate.closed")), 1L); // not inside the join on Folia
        }
        if (!auth.passed(event.getPlayer())) {
            event.setJoinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        auth.quit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuitText(PlayerQuitEvent event) {
        if (out(event.getPlayer())) {
            event.setQuitMessage(null);
        }
    }

    // ---------------------------------------------------------------- waiting

    private boolean out(Entity e) {
        return e instanceof Player && !auth.passed((Player) e) && !e.hasMetadata("NPC");
    }

    private void stop(Entity e, Cancellable event) {
        if (out(e)) {
            event.setCancelled(true);
        }
    }

    /** Our listener has to see a command before all others: the password must not reach a plugin that watches commands. */
    void first() {
        HandlerList list = PlayerCommandPreprocessEvent.getHandlerList();
        for (RegisteredListener l : list.getRegisteredListeners()) {
            if (l.getPriority() == EventPriority.LOWEST && l.getListener() != this) {
                list.unregister(l);
                list.register(l);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String line = event.getMessage();
        String[] parts = line.replaceFirst("^/", "").trim().split("\\s+");
        String word = parts[0].toLowerCase(Locale.ROOT);
        Player p = event.getPlayer();
        if (auth.isSecret(word) && auth.ours(word)) {
            String[] args = new String[parts.length - 1];
            System.arraycopy(parts, 1, args, 0, args.length);
            event.setMessage("/" + parts[0]);
            event.setCancelled(true);
            plugin.sched().with(p, () -> plugin.commands().dispatch(p, parts[0], args));
        } else if (out(p) && !auth.isAllowed(word)) {
            event.setMessage("/" + parts[0]);
            event.setCancelled(true);
            Visitor v = auth.visitor(p);
            if (v != null) {
                auth.remind(v);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        if (out(event.getPlayer())) {
            event.setMessage("");
            event.setCancelled(true);
            Visitor v = auth.visitor(event.getPlayer());
            if (v != null) {
                plugin.sched().entity(event.getPlayer(), () -> auth.remind(v));
            }
            return;
        }
        try {
            event.getRecipients().removeIf(this::out);
        } catch (UnsupportedOperationException ignored) {
            // another plugin has made the list read-only
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommands(PlayerCommandSendEvent event) {
        if (out(event.getPlayer())) {
            event.getCommands().removeIf(c -> !auth.isAllowed(c.toLowerCase(Locale.ROOT)) || c.contains(":"));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTab(TabCompleteEvent event) {
        if (event.getSender() instanceof Player) {
            stop((Player) event.getSender(), event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to != null && out(event.getPlayer()) && (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY())) {
            Location stay = from.clone(); // looking around and falling down are fine
            stay.setYaw(to.getYaw());
            stay.setPitch(to.getPitch());
            stay.setY(Math.min(from.getY(), to.getY()));
            event.setTo(stay);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(PlayerPortalEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (out(event.getPlayer())) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntity(PlayerInteractEntityEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityAt(PlayerInteractAtEntityEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        stop(event.getEntity(), event);
        if (event instanceof EntityDamageByEntityEvent) {
            Entity by = ((EntityDamageByEntityEvent) event).getDamager();
            stop(by, event);
            if (by instanceof Projectile && ((Projectile) by).getShooter() instanceof Player) {
                stop((Player) ((Projectile) by).getShooter(), event);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent event) {
        stop(event.getTarget(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFood(FoodLevelChangeEvent event) {
        stop(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockDamage(BlockDamageEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSign(SignChangeEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        stop(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onOpen(InventoryOpenEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        stop(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        stop(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHeld(PlayerItemHeldEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFill(PlayerBucketFillEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBed(PlayerBedEnterEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBook(PlayerEditBookEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLectern(PlayerTakeLecternBookEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFish(PlayerFishEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEat(PlayerItemConsumeEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onShear(PlayerShearEntityEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFly(PlayerToggleFlightEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwing(PlayerAnimationEvent event) {
        stop(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onShoot(EntityShootBowEvent event) {
        stop(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player) {
            stop((Player) event.getEntity().getShooter(), event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicle(VehicleEnterEvent event) {
        if (!out(event.getEntered())) {
            return;
        }
        Player p = (Player) event.getEntered();
        Visitor v = auth.visitor(p);
        if (v != null && !v.arriving) {
            event.setCancelled(true);
        } else if (v != null) { // a no would make the server delete the animal with its chest; he is taken off a tick later
            auth.limbo().mounted(v, event.getVehicle());
        }
    }

    /** These two have their packets stopped before; this is for whatever else leads here. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onMode(PlayerGameModeChangeEvent event) {
        if (out(event.getPlayer()) && !byPlugin(event)) {
            event.setCancelled(true);
        }
    }

    private static boolean byPlugin(PlayerGameModeChangeEvent event) {
        try {
            String cause = String.valueOf(PlayerGameModeChangeEvent.class.getMethod("getCause").invoke(event));
            return cause.equals("PLUGIN") || cause.equals("DEFAULT_GAMEMODE");
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent event) {
        switch (event.getCause()) {
            case SPECTATE:
            case ENDER_PEARL:
            case CHORUS_FRUIT:
                stop(event.getPlayer(), event);
                break;
            default:
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        if (out(event.getPlayer())) {
            Location to = auth.limbo().respawns(event.getPlayer(), event.getRespawnLocation());
            if (to != null) {
                event.setRespawnLocation(to);
            }
        }
    }
}
