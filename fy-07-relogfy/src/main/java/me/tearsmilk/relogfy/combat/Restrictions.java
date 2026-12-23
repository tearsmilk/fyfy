package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.hook.Hooks;
import me.tearsmilk.relogfy.util.Compat;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.FormattedCommandAlias;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** What a player may not do while in combat. */
public final class Restrictions implements Listener {

    private static final List<String> OWN = Arrays.asList("relog", "relogfy");
    private static final long SOFT_LANDING_MILLIS = 15_000L;

    /** Nobody covers this many blocks in four ticks without a teleport, not even on an elytra. */
    private static final double JUMP_BLOCKS = 24D;
    /** The exit portal of the End is always around 0, 0. */
    private static final double END_PORTAL_AREA = 12D;
    private static final long OWN_JUMP_MILLIS = 2_000L;
    /** ChestFy puts its storage in place of the ender chest, so the rule for ender chests is meant for it too. */
    private static final String CHESTFY_STORAGE = "me.tearsmilk.chestfy.chest.StorageHolder";

    private final RelogFyPlugin plugin;
    /** Players whose permission to fly was taken away for the fight. */
    private final Set<UUID> grounded = ConcurrentHashMap.newKeySet();
    /** Thrown out of the air by the plugin itself: the first fall does no damage. */
    private final Map<UUID, Long> softLanding = new ConcurrentHashMap<>();
    /** Players looking into a forbidden container right now. */
    private final Set<UUID> looking = ConcurrentHashMap.newKeySet();
    /** Our own teleports out of a safe region. */
    private final Set<UUID> sendingBack = ConcurrentHashMap.newKeySet();
    /** Where the player was a moment ago: a rider, on Folia everybody. */
    private final Map<UUID, Location> lastSeen = new ConcurrentHashMap<>();
    /** Folia only: places a jump may lead to, his own pearls and chorus, and until when. */
    private final Map<UUID, Map<Location, Long>> mayJump = new ConcurrentHashMap<>();

    public Restrictions(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Tag blocked(Player player, String bypass) {
        Tag tag = plugin.combat().get(player.getUniqueId());
        return tag == null || player.hasPermission("relogfy.bypass." + bypass) ? null : tag;
    }

    private void deny(Cancellable event, Player player, Tag tag, String message) {
        event.setCancelled(true);
        tell(player, tag, message);
    }

    private void tell(Player player, Tag tag, String message) {
        if (plugin.throttle(player, message, 1500L)) {
            plugin.messages().send(player, "denied." + message, "time", String.valueOf(tag.secondsLeft()));
            Compat.sound(player, plugin.settings().soundDenied);
        }
    }

    /** Combat has just started. */
    public void apply(Player player) {
        Settings s = plugin.settings();
        if (!player.hasPermission("relogfy.bypass.movement")) {
            boolean inAir = player.isFlying() || player.isGliding();
            if (s.gamemode && (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR)) {
                player.setGameMode(GameMode.SURVIVAL);
            }
            if (s.flight && player.getAllowFlight() && player.getGameMode() != GameMode.CREATIVE
                    && player.getGameMode() != GameMode.SPECTATOR) {
                player.setFlying(false);
                player.setAllowFlight(false);
                grounded.add(player.getUniqueId());
            }
            if (s.elytra && player.isGliding()) {
                player.setGliding(false);
            }
            if (inAir && !player.isFlying() && !player.isGliding()) {
                softLanding.put(player.getUniqueId(), Tag.now() + SOFT_LANDING_MILLIS);
            }
            if (s.god) {
                if (player.isInvulnerable()) {
                    player.setInvulnerable(false);
                }
                Hooks.essentialsGodOff(player);
            }
            if (s.invisibility) {
                player.removePotionEffect(PotionEffectType.INVISIBILITY);
            }
        }
        if (looking.remove(player.getUniqueId()) && !player.hasPermission("relogfy.bypass.containers")) {
            player.closeInventory();
        }
    }

    /** Another plugin or an admin may have given it back in the middle of the fight. */
    public void keepOnTheGround(Player player) {
        Settings s = plugin.settings();
        if (player.isFlying() && s.flight && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR
                || player.isGliding() && s.elytra) {
            if (!player.hasPermission("relogfy.bypass.movement")) {
                apply(player);
            }
        }
    }

    /** Combat is over or the player leaves. */
    public void release(Player player) {
        if (grounded.remove(player.getUniqueId())) {
            player.setAllowFlight(true);
        }
        lastSeen.remove(player.getUniqueId());
        mayJump.remove(player.getUniqueId());
        plugin.wall().clear(player);
    }

    public void forget(UUID player) {
        softLanding.remove(player);
        looking.remove(player);
        grounded.remove(player);
    }

    // ---------------------------------------------------------------- commands

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandFirst(PlayerCommandPreprocessEvent event) {
        checkCommand(event);
    }

    /** Again at the end: another plugin may have replaced the text with a forbidden command. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommandLast(PlayerCommandPreprocessEvent event) {
        checkCommand(event);
    }

    private void checkCommand(PlayerCommandPreprocessEvent event) {
        Settings s = plugin.settings();
        if (s.commandMode.equals("none") || own(event.getMessage())) {
            return;
        }
        Tag tag = blocked(event.getPlayer(), "commands");
        if (tag != null && listed(s.commandList, event.getMessage()) == s.commandMode.equals("deny")) {
            deny(event, event.getPlayer(), tag, "command");
        }
    }

    private boolean own(String message) {
        CommandMap map = Compat.commandMap();
        Command typed = map == null ? null : map.getCommand(label(message));
        return typed instanceof PluginCommand ? ((PluginCommand) typed).getPlugin() == plugin
                : typed == null && OWN.contains(clean(message).split(" ", 2)[0]);
    }

    private static String label(String message) {
        return message.trim().replaceFirst("^/\\s*", "").split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
    }

    /** Whether "/essentials:ehome base" is meant by "home" in the list, aliases included. */
    static boolean listed(List<String> list, String message) {
        return listed(list, message, 0);
    }

    private static boolean listed(List<String> list, String message, int depth) {
        String line = clean(message);
        if (line.isEmpty()) {
            return false;
        }
        String label = line.split(" ", 2)[0];
        CommandMap map = Compat.commandMap();
        Command typed = map == null ? null : map.getCommand(label(message));
        for (String raw : list) {
            String entry = clean(raw);
            if (entry.isEmpty()) {
                continue;
            }
            String[] parts = entry.split(" ", 2);
            boolean same = parts[0].equals(label);
            if (!same && typed != null) {
                same = parts[0].equals(typed.getName().toLowerCase(Locale.ROOT)) || containsIgnoreCase(typed.getAliases(), parts[0])
                        || typed == map.getCommand(parts[0]);
            }
            if (same && (parts.length == 1 || (line + " ").startsWith(label + " " + parts[1] + " "))) {
                return true;
            }
        }
        // an alias from commands.yml runs its commands past the event that is listened to here
        if (depth < 5 && typed instanceof FormattedCommandAlias) {
            for (String target : Compat.aliasTargets((FormattedCommandAlias) typed)) {
                if (listed(list, target, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsIgnoreCase(List<String> names, String name) {
        for (String n : names) {
            if (n.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /** Lower case, no slash, no "plugin:" in front, single spaces. */
    static String clean(String command) {
        String line = command.trim().replaceFirst("^/\\s*", "").replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        int space = line.indexOf(' ');
        String label = space < 0 ? line : line.substring(0, space);
        int colon = label.indexOf(':');
        return colon >= 0 ? line.substring(colon + 1) : line;
    }

    // --------------------------------------------------------------- teleports

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        checkTeleport(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        checkTeleport(event);
    }

    private void checkTeleport(PlayerTeleportEvent event) {
        Settings s = plugin.settings();
        Player player = event.getPlayer();
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        Tag tag = plugin.combat().get(player.getUniqueId());
        if (tag == null || sendingBack.contains(player.getUniqueId())) {
            return;
        }
        boolean sameWorld = to.getWorld().equals(from.getWorld());
        if (s.teleports && !player.hasPermission("relogfy.bypass.teleport")) {
            if (!sameWorld && s.denyWorldChange) {
                deny(event, player, tag, "world");
                return;
            }
            String cause = event.getCause().name().equals("CONSUMABLE_EFFECT") ? "CHORUS_FRUIT" : event.getCause().name();
            boolean near = cause.equals("PLUGIN") && sameWorld && to.distanceSquared(from) < s.teleportShort * s.teleportShort;
            if (s.teleportCauses.contains(cause) && !near) {
                deny(event, player, tag, "teleport");
                return;
            }
        }
        if (entersSafeZone(s, player, from, to)) {
            deny(event, player, tag, "region");
        }
    }

    /**
     * Folia calls no event for teleports and portals of players. There a jump is noticed
     * afterwards and the player is sent back. Called every few ticks while he is in combat.
     */
    public void watchJumps(Player player, Tag tag) {
        Settings s = plugin.settings();
        UUID id = player.getUniqueId();
        Location now = player.getLocation();
        Location last = lastSeen.put(id, now);
        if (last == null) {
            return;
        }
        boolean sameWorld = now.getWorld().equals(last.getWorld());
        boolean far = far(s, last, now);
        String denied = null;
        if (s.teleports && far && !player.hasPermission("relogfy.bypass.teleport")) {
            if (!sameWorld && s.denyWorldChange) {
                denied = "world";
            } else if (s.teleportCauses.contains("PLUGIN") && !ownJump(s, id, now)) {
                denied = "teleport";
            }
        }
        if (denied == null && entersSafeZone(s, player, last, now)) {
            denied = "region";
        }
        if (denied != null) {
            lastSeen.put(id, last);
            tell(player, tag, denied);
            sendBack(player, last);
        }
    }

    private static boolean far(Settings s, Location from, Location to) {
        return !to.getWorld().equals(from.getWorld()) || Math.pow(to.getX() - from.getX(), 2) + Math.pow(to.getZ() - from.getZ(), 2)
                > Math.pow(Math.max(JUMP_BLOCKS, s.teleportShort), 2);
    }

    /** Near a place his pearl or chorus has just led to. */
    private boolean ownJump(Settings s, UUID id, Location now) {
        Map<Location, Long> places = mayJump.get(id);
        if (places == null) {
            return false;
        }
        places.values().removeIf(until -> until <= Tag.now());
        for (Location place : places.keySet()) {
            if (!far(s, place, now)) {
                return true;
            }
        }
        return false;
    }

    private void mayJump(Player player, Location to) {
        mayJump.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>()).put(to, Tag.now() + OWN_JUMP_MILLIS);
    }

    /**
     * Folia only. After a lag the packets of a second arrive at once, and a gliding player covers more than
     * JUMP_BLOCKS with them. So his flight is followed step by step; a step that does not begin where the
     * last one ended is left to watchJumps.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGlideStep(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (!plugin.sched().isFolia() || to == null || !player.isGliding() || event instanceof PlayerTeleportEvent) {
            return;
        }
        lastSeen.computeIfPresent(player.getUniqueId(), (id, last) -> last.getWorld().equals(event.getFrom().getWorld())
                && last.distanceSquared(event.getFrom()) < 1D && !entersSafeZone(plugin.settings(), player, last, to) ? to.clone() : last);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearlLands(ProjectileHitEvent event) {
        if (plugin.sched().isFolia() && event.getEntity() instanceof EnderPearl && event.getEntity().getShooter() instanceof Player
                && !plugin.settings().teleportCauses.contains("ENDER_PEARL")) {
            mayJump((Player) event.getEntity().getShooter(), event.getEntity().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChorus(PlayerItemConsumeEvent event) {
        if (plugin.sched().isFolia() && event.getItem().getType() == Material.CHORUS_FRUIT
                && !plugin.settings().teleportCauses.contains("CHORUS_FRUIT")) {
            mayJump(event.getPlayer(), event.getPlayer().getLocation());
        }
    }

    // ------------------------------------------------------------ safe regions

    public boolean safe(Settings s, Location at) {
        return (s.privateRegions ? plugin.zones().closedToStrangers(at) : plugin.zones().noPvp(at))
                || plugin.zones().inside(at, s.safeRegions);
    }

    private boolean entersSafeZone(Settings s, Player player, Location from, Location to) {
        return s.regions && plugin.zones().available() && !player.hasPermission("relogfy.bypass.regions")
                && safe(s, to) && !safe(s, from);
    }

    private static boolean sameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()
                && a.getWorld() == b.getWorld();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        Player player = event.getPlayer();
        Tag tag = to == null ? null : plugin.combat().get(player.getUniqueId());
        if (tag == null) {
            return;
        }
        if (leavesTheEnd(plugin.settings(), player, event.getFrom(), to)) {
            deny(event, player, tag, "world");
            Vector away = to.toVector().setY(0); // this portal is always at 0, 0
            Vector v = away.lengthSquared() > 0.01D ? away.normalize().multiply(0.6D) : new Vector(0.6D, 0D, 0D);
            plugin.sched().entity(player, () -> player.setVelocity(v.setY(0.45D)));
            return;
        }
        if (sameBlock(from, to) || !entersSafeZone(plugin.settings(), player, from, to)) {
            return;
        }
        deny(event, player, tag, "region");
        plugin.wall().update(player, true);
        double push = plugin.settings().pushBack;
        Vector back = from.toVector().subtract(to.toVector()).setY(0);
        if (push > 0D) {
            Vector v = back.lengthSquared() > 1.0E-6 ? back.normalize().multiply(push) : new Vector();
            plugin.sched().entity(player, () -> player.setVelocity(v.setY(0.15D)));
        }
    }

    /**
     * The portal back from the End is a respawn for the game: there is nothing to cancel once it is touched,
     * and it is touched before the move event. So the player is stopped one step earlier.
     */
    private boolean leavesTheEnd(Settings s, Player player, Location from, Location to) {
        World world = to.getWorld();
        if (world == null || world.getEnvironment() != World.Environment.THE_END || !s.teleports
                || Math.abs(to.getX()) > END_PORTAL_AREA || Math.abs(to.getZ()) > END_PORTAL_AREA
                || !s.denyWorldChange && !s.teleportCauses.contains("END_PORTAL") || player.hasPermission("relogfy.bypass.teleport")) {
            return false;
        }
        double side = 0.6D + Math.max(Math.abs(to.getX() - from.getX()), Math.abs(to.getZ() - from.getZ()));
        // the server moves the player by his speed on its own, ahead of what the client says
        double fall = Math.max(from.getY() - to.getY(), -player.getVelocity().getY());
        int bottom = (int) Math.floor(to.getY() - Math.min(8D, Math.max(0D, fall) * 2D + 0.5D));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Location at = to.clone().add(dx * side, 0D, dz * side);
                for (int y = at.getBlockY(); y >= bottom && plugin.sched().owns(at); y--) {
                    if (world.getBlockAt(at.getBlockX(), y, at.getBlockZ()).getType() == Material.END_PORTAL) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Only boats and minecarts tell about their movement. A passenger of a pig or of somebody
     * else's camel is watched here, every few ticks while he is in combat.
     */
    public void watchRide(Player player, Tag tag) {
        UUID id = player.getUniqueId();
        if (!player.isInsideVehicle()) {
            lastSeen.remove(id);
            return;
        }
        Location now = player.getLocation();
        Location last = lastSeen.get(id);
        if (last != null && entersSafeZone(plugin.settings(), player, last, now)) {
            tell(player, tag, "region");
            sendBack(player, last);
        } else {
            lastSeen.put(id, now);
        }
    }

    /** Off the vehicle and back to a place where the player has just been. */
    private void sendBack(Player player, Location to) {
        player.leaveVehicle();
        if (plugin.sched().isFolia()) {
            Compat.teleport(player, to);
            return;
        }
        sendingBack.add(player.getUniqueId());
        try {
            player.teleport(to);
        } finally {
            sendingBack.remove(player.getUniqueId());
        }
    }

    @EventHandler
    public void onRide(VehicleMoveEvent event) {
        if (sameBlock(event.getFrom(), event.getTo()) || !plugin.zones().available()) {
            return;
        }
        Vehicle vehicle = event.getVehicle();
        for (Entity rider : vehicle.getPassengers()) {
            if (!(rider instanceof Player)) {
                continue;
            }
            Player player = (Player) rider;
            Tag tag = plugin.combat().get(player.getUniqueId());
            if (tag != null && entersSafeZone(plugin.settings(), player, event.getFrom(), event.getTo())) {
                tell(player, tag, "region");
                Vector back = event.getFrom().toVector().subtract(event.getTo().toVector()).setY(0);
                Vector v = back.lengthSquared() > 1.0E-6 ? back.normalize().multiply(0.8D).setY(0.2D) : new Vector(0D, 0.2D, 0D);
                Location outside = event.getFrom();
                plugin.sched().entity(player, () -> {
                    sendBack(player, new Location(outside.getWorld(), outside.getX(), outside.getY(), outside.getZ(),
                            player.getLocation().getYaw(), player.getLocation().getPitch()));
                    player.setVelocity(v);
                });
                return;
            }
        }
    }

    // ---------------------------------------------------------------- movement

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && plugin.settings().elytra && event.getEntity() instanceof Player) {
            Player player = (Player) event.getEntity();
            Tag tag = blocked(player, "movement");
            if (tag != null) {
                deny(event, player, tag, "elytra");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRiptide(PlayerRiptideEvent event) {
        if (!plugin.settings().riptide) {
            return;
        }
        Player player = event.getPlayer();
        Tag tag = blocked(player, "movement");
        if (tag != null) {
            tell(player, tag, "riptide"); // the event cannot be cancelled: the speed is taken away instead
            plugin.sched().entity(player, () -> player.setVelocity(new Vector()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        if (event.isFlying() && plugin.settings().flight) {
            Tag tag = blocked(event.getPlayer(), "movement");
            if (tag != null) {
                deny(event, event.getPlayer(), tag, "flight");
                event.getPlayer().setAllowFlight(false);
                grounded.add(event.getPlayer().getUniqueId());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (plugin.settings().gamemode && (event.getNewGameMode() == GameMode.CREATIVE || event.getNewGameMode() == GameMode.SPECTATOR)) {
            Tag tag = blocked(event.getPlayer(), "movement");
            if (tag != null) {
                deny(event, event.getPlayer(), tag, "gamemode");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEffect(EntityPotionEffectEvent event) {
        if (!plugin.settings().invisibility || !(event.getEntity() instanceof Player) || event.getNewEffect() == null
                || event.getAction() == EntityPotionEffectEvent.Action.REMOVED
                || event.getAction() == EntityPotionEffectEvent.Action.CLEARED
                || !event.getModifiedType().equals(PotionEffectType.INVISIBILITY)) {
            return;
        }
        Player player = (Player) event.getEntity();
        Tag tag = blocked(player, "movement");
        if (tag != null) {
            deny(event, player, tag, "invisibility");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player) {
            Long until = softLanding.remove(event.getEntity().getUniqueId());
            if (until != null && until > Tag.now()) {
                event.setCancelled(true);
            }
        }
    }

    // -------------------------------------------------------------- containers

    private static boolean forbidden(Settings s, InventoryOpenEvent event) {
        InventoryType type = event.getInventory().getType();
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder != null && holder.getClass().getName().equals(CHESTFY_STORAGE)) {
            return s.containerTypes.contains(InventoryType.ENDER_CHEST.name());
        }
        boolean real = type == InventoryType.ENDER_CHEST || holder instanceof BlockState || holder instanceof DoubleChest
                || holder instanceof Entity;
        return real ? s.containerTypes.contains(type.name()) : s.pluginMenus && type == InventoryType.CHEST;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!plugin.settings().containers || !(event.getPlayer() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getPlayer();
        Tag tag = blocked(player, "containers");
        if (tag != null && forbidden(plugin.settings(), event)) {
            deny(event, player, tag, "container");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpened(InventoryOpenEvent event) {
        if (plugin.settings().containers && forbidden(plugin.settings(), event)) {
            looking.add(event.getPlayer().getUniqueId());
        } else {
            looking.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        looking.remove(event.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- building

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (plugin.settings().denyPlace) {
            Tag tag = blocked(event.getPlayer(), "build");
            if (tag != null) {
                deny(event, event.getPlayer(), tag, "place");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (plugin.settings().denyBreak) {
            Tag tag = blocked(event.getPlayer(), "build");
            if (tag != null) {
                deny(event, event.getPlayer(), tag, "break");
            }
        }
    }
}
