package me.tearsmilk.bowfy.listener;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.event.BowModeSwitchEvent;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType.Wear;
import me.tearsmilk.bowfy.mode.Ammo;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.shot.Shooter;
import me.tearsmilk.bowfy.util.Compat;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Everything a player does with the bow in hand. */
public final class BowListener implements Listener {

    /** Since 1.20.5 the server takes the arrow before the shoot event. */
    private static final boolean EARLY = Compat.atLeast(1, 20, 5);

    private final BowFyPlugin plugin;
    private final Map<UUID, Long> clicked = new ConcurrentHashMap<>();
    private final Map<UUID, Long> crossbow = new ConcurrentHashMap<>();

    public BowListener(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        BowState bow = plugin.items().read(event.getBow());
        if (bow == null) {
            return;
        }
        event.setCancelled(true); // our own projectile flies instead of the vanilla arrow
        Player player = (Player) event.getEntity();
        EquipmentSlot hand = event.getHand();
        ItemStack item = event.getBow();
        ItemStack used = event.getConsumable();
        // The server has already taken the arrow: always for a crossbow, since 1.20.5 for a bow as well.
        // It does not return it for a cancelled shot, so we do.
        boolean taken = player.getGameMode() != GameMode.CREATIVE && (item.getType() == Material.CROSSBOW || EARLY)
                && !(EARLY && Shooter.level(item, "infinity") > 0 && (used == null || used.getType() == Material.ARROW));
        if (item.getType() != Material.CROSSBOW) {
            // Not the speed of the arrow: that one includes how the shooter moves.
            double force = event.getForce(); // 0..1; some builds report the arrow speed, which is three times that
            double draw = Math.min(1D, force > 1.0001D ? force / 3D : force);
            if (taken) {
                giveBack(player, one(used));
            }
            plugin.shooter().fire(player, item, bow, draw, false, 0D);
            plugin.sched().entity(player, player::updateInventory); // the client has already taken an arrow away
            return;
        }
        if (busy(crossbow, player, 45)) {
            return; // the other arrows of Multishot
        }
        ItemStack back = one(used != null && used.getType() != Material.AIR ? used : charged(item));
        Mode mode = plugin.modes().get(bow.mode);
        boolean fired = plugin.shooter().fire(player, item, bow, 1D, true, 0D);
        if (taken && (!fired || mode.ammo.type != Ammo.Type.ARROW || mode.ammo.amount <= 0)) {
            plugin.sched().entity(player, () -> {
                if (!loaded(Shooter.held(player, hand))) {
                    giveBack(player, back);
                }
            });
        }
    }

    private static ItemStack one(ItemStack item) {
        ItemStack copy = item == null || item.getType() == Material.AIR ? new ItemStack(Material.ARROW) : item.clone();
        copy.setAmount(1);
        return copy;
    }

    /** What a crossbow is loaded with, or null. */
    private static ItemStack charged(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        return meta instanceof CrossbowMeta && ((CrossbowMeta) meta).hasChargedProjectiles()
                ? ((CrossbowMeta) meta).getChargedProjectiles().get(0) : null;
    }

    private static void giveBack(Player player, ItemStack arrow) {
        for (ItemStack rest : player.getInventory().addItem(arrow).values()) {
            player.getWorld().dropItem(player.getLocation(), rest);
        }
    }

    private static boolean loaded(ItemStack item) {
        ItemMeta meta = item == null ? null : item.getItemMeta();
        return meta instanceof CrossbowMeta && ((CrossbowMeta) meta).hasChargedProjectiles();
    }

    /** @return true when the same thing happened less than this many milliseconds ago */
    private static boolean busy(Map<UUID, Long> last, Player player, long millis) {
        long now = System.currentTimeMillis();
        Long before = last.get(player.getUniqueId());
        if (before != null && now - before < millis) {
            return true;
        }
        last.put(player.getUniqueId(), now);
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL || event.getHand() == null) {
            return;
        }
        BowState bow = plugin.items().read(event.getItem());
        if (bow == null) {
            return;
        }
        Player player = event.getPlayer();
        boolean right = event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (player.isSneaking()) {
            if (right && plugin.getConfig().getBoolean("switch.sneak-right-click", true)) {
                event.setCancelled(true);
                event.setUseItemInHand(Event.Result.DENY);
                // A click on a block arrives twice: for the block and for the item.
                if (!busy(clicked, player, 120)) {
                    step(player, event.getHand(), 1);
                }
                return;
            }
            if (!right && plugin.getConfig().getBoolean("switch.sneak-left-click-menu", true)) {
                event.setCancelled(true);
                if (!busy(clicked, player, 250)) {
                    plugin.sched().entity(player, () -> plugin.menus().wheel(player, 0));
                }
                return;
            }
        }
        if (right && event.useItemInHand() != Event.Result.DENY
                && !(event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                && event.getClickedBlock().getType().isInteractable() && !player.isSneaking())) {
            clickShot(event, player, bow);
        }
    }

    /** Items that cannot be drawn, and bows whose mode needs no arrows while the player has none. */
    private void clickShot(PlayerInteractEvent event, Player player, BowState bow) {
        ItemStack item = event.getItem();
        Material type = item.getType();
        double draw;
        if (type == Material.BOW || type == Material.CROSSBOW) {
            Mode mode = plugin.modes().get(bow.mode);
            if (mode == null || mode.ammo.type == Ammo.Type.ARROW && mode.ammo.amount > 0 || player.getGameMode() == GameMode.CREATIVE
                    || Shooter.hasArrows(player) || loaded(item)) {
                return; // drawn and released as usual
            }
            draw = plugin.getConfig().getDouble("draw.without-arrows", 0.6D);
        } else {
            draw = plugin.getConfig().getDouble("draw.click", 1D);
        }
        event.setUseItemInHand(Event.Result.DENY);
        if (!busy(clicked, player, 180)) {
            plugin.shooter().fire(player, item, bow, draw, false, plugin.getConfig().getDouble("draw.click-pause", 1D));
        }
    }

    /** Sneak and turn the mouse wheel. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWheel(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        int by = event.getNewSlot() - event.getPreviousSlot();
        if (by == 8 || by == -8) {
            by = -by / 8;
        }
        if (!player.isSneaking() || Math.abs(by) != 1 || !plugin.getConfig().getBoolean("switch.sneak-scroll", true)
                || plugin.items().read(player.getInventory().getItem(event.getPreviousSlot())) == null) {
            return;
        }
        event.setCancelled(true);
        step(player, EquipmentSlot.HAND, by);
    }

    private void step(Player player, EquipmentSlot hand, int by) {
        BowState bow = plugin.items().read(Shooter.held(player, hand));
        if (bow == null) {
            return;
        }
        List<Mode> modes = plugin.items().usable(player, bow);
        if (modes.isEmpty()) {
            Shooter.bar(player, plugin.messages().get("use.no-mode"));
            return;
        }
        int now = modes.indexOf(plugin.modes().get(bow.mode));
        select(player, hand, modes.get(now < 0 ? 0 : Math.floorMod(now + by, modes.size())));
    }

    /** Switch the held bow to a mode. @return whether it is selected now */
    public boolean select(Player player, EquipmentSlot hand, Mode mode) {
        ItemStack item = Shooter.held(player, hand);
        BowState bow = plugin.items().read(item);
        if (bow == null || !plugin.items().canUse(player, bow, mode)) {
            return false;
        }
        if (!mode.id.equals(bow.mode)) {
            BowModeSwitchEvent event = new BowModeSwitchEvent(player, bow.mode, mode.id);
            plugin.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return false;
            }
            bow.mode = mode.id;
            Shooter.hold(player, hand, plugin.items().write(item, bow));
        }
        Shooter.bar(player, plugin.messages().get("use.switched", "mode", mode.name, "rarity", mode.rarity.name));
        Compat.sound(player.getLocation(), plugin.getConfig().getString("effects.switch-sound", ""), 0.6f, 1.6f);
        Location l = player.getLocation().add(0, 1, 0);
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * i / 8;
            Compat.spawn(l.getWorld(), Compat.particle("dust"), l.clone().add(Math.cos(a) * 0.8, 0, Math.sin(a) * 0.8), 1, 0, 0, mode.rgb);
        }
        return true;
    }

    /** Every half second: mode, cooldown and ammunition above the hotbar, a few sparks near the hand. */
    public void show(Player player) {
        for (EquipmentSlot hand : new EquipmentSlot[] {EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
            BowState bow = plugin.items().read(Shooter.held(player, hand));
            if (bow == null) {
                continue;
            }
            if (plugin.items().owes(bow.unique)) {
                plugin.shooter().settle(player, bow.unique);
            }
            Mode mode = plugin.modes().get(bow.mode);
            if (mode == null) {
                return;
            }
            if (plugin.getConfig().getBoolean("effects.actionbar", true) && !plugin.shooter().quiet(player)) {
                double left = plugin.shooter().cooldown(player, mode);
                String state = left > 0 ? plugin.messages().get("use.bar-wait", "time", String.format(java.util.Locale.US, "%.1f", left))
                        : plugin.messages().get("use.bar-ready");
                String wear = bow.type.wear == Wear.NONE ? "" : plugin.messages().get("use.bar-wear",
                        "left", String.valueOf(bow.left), "max", String.valueOf(bow.type.wearMax));
                Shooter.bar(player, plugin.messages().get("use.bar", "mode", mode.name, "rarity", mode.rarity.name, "state", state, "wear", wear));
            }
            if (plugin.getConfig().getBoolean("effects.hand-particles", true)) {
                Location eye = player.getEyeLocation();
                Vector look = eye.getDirection();
                double yaw = Math.toRadians(eye.getYaw());
                double side = hand == EquipmentSlot.HAND ? 0.4 : -0.4;
                eye.add(look.multiply(0.7)).add(-Math.cos(yaw) * side, -0.45, -Math.sin(yaw) * side);
                sparks(player, eye, mode.rgb);
            }
            return;
        }
    }

    /** Sparks must not give away somebody who is hidden. */
    private static void sparks(Player player, Location at, int[] rgb) {
        boolean hidden = player.getGameMode() == GameMode.SPECTATOR || player.hasPotionEffect(PotionEffectType.INVISIBILITY);
        for (MetadataValue v : player.getMetadata("vanished")) { // the mark all vanish plugins set
            hidden |= v.asBoolean();
        }
        if (hidden) {
            player.spawnParticle(Compat.particle("dust"), at, 2, 0.06, 0.06, 0.06, 0,
                    new Particle.DustOptions(Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.4f));
        } else {
            Compat.spawn(at.getWorld(), Compat.particle("dust"), at, 2, 0.06, 0, rgb);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clicked.remove(event.getPlayer().getUniqueId());
        crossbow.remove(event.getPlayer().getUniqueId());
    }
}
