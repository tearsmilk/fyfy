package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.event.BowShootEvent;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType.Wear;
import me.tearsmilk.bowfy.economy.Economy;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.mode.Ammo;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Compat;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Turns a released bow into projectiles: checks, price, cooldown, wear, launch. */
public final class Shooter implements Listener {

    private static final String ANY_ARROW = "any-arrow";

    private final BowFyPlugin plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> soft = new ConcurrentHashMap<>();
    private final Map<UUID, Long> quiet = new ConcurrentHashMap<>();

    public Shooter(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param draw      0..1
     * @param paidArrow an arrow is already gone (a loaded crossbow)
     * @param pause     seconds until this mode can be shot again, at least
     * @return whether the shot was fired and paid for
     */
    public boolean fire(Player player, ItemStack item, BowState bow, double draw, boolean paidArrow, double pause) {
        if (!player.hasPermission("bowfy.use") || plugin.getConfig().getStringList("disabled-worlds").contains(player.getWorld().getName())) {
            plugin.messages().send(player, "use.forbidden");
            return false;
        }
        Mode mode = plugin.modes().get(bow.mode);
        if (!plugin.items().canUse(player, bow, mode)) {
            say(player, plugin.messages().get("use.no-mode"));
            return false;
        }
        double left = cooldown(player, mode);
        if (left > 0) {
            say(player, plugin.messages().get("use.cooldown", "mode", mode.name, "time", String.format(Locale.US, "%.1f", left)));
            return false;
        }
        if (bow.spent()) {
            say(player, plugin.messages().get("use.worn"));
            Compat.sound(player.getLocation(), "block.dispenser.fail", 0.8f, 1f);
            return false;
        }
        boolean free = player.getGameMode() == GameMode.CREATIVE;
        if (!free && !pay(player, item, mode.ammo, paidArrow, false)) {
            say(player, plugin.messages().get("use.no-ammo." + mode.ammo.type.name().toLowerCase(Locale.ROOT),
                    "mode", mode.name, "amount", amount(mode.ammo), "item", itemName(mode.ammo)));
            Compat.sound(player.getLocation(), "block.dispenser.fail", 0.8f, 1.2f);
            return false;
        }
        boolean enchants = plugin.getConfig().getBoolean("combat.bow-enchants", true);
        int power = enchants ? level(item, "power") : 0;
        double strength = scale(draw, mode.minDamage) * bow.damage() * (power > 0 ? 1.25D + power * 0.25D : 1D);
        BowShootEvent event = new BowShootEvent(player, mode.id, draw, strength);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        if (!free && !pay(player, item, mode.ammo, paidArrow, true)) {
            plugin.messages().send(player, "shop.failed"); // the money or the items went away in the meantime
            return false;
        }
        double wait = Math.max(mode.cooldown, pause) * bow.cooldown();
        if (wait > 0 && !player.hasPermission("bowfy.nocooldown")) {
            cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>())
                    .put(mode.id, System.currentTimeMillis() + (long) (wait * 1000D));
        }
        if (!free && bow.type.wear != Wear.NONE) {
            wear(player, bow, item);
        }
        launch(player, mode, event.getPower(), scale(draw, mode.minSpeed) * bow.speed(),
                enchants && level(item, "flame") > 0, enchants ? level(item, "punch") : 0, bow.unique);
        return true;
    }

    /** A shot without a bow, for the API. */
    public boolean free(Player player, Mode mode, double draw) {
        double d = Math.max(0D, Math.min(1D, draw));
        BowShootEvent event = new BowShootEvent(player, mode.id, d, scale(d, mode.minDamage));
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        launch(player, mode, event.getPower(), scale(d, mode.minSpeed), false, 0, null);
        return true;
    }

    private static double scale(double draw, double min) {
        return min + (1D - min) * Math.max(0D, Math.min(1D, draw));
    }

    private void launch(Player player, Mode mode, double power, double speed, boolean flame, int punch, String bow) {
        long ticket = plugin.shots().ticket(player);
        for (int b = 0; b < mode.burst; b++) {
            String needed = b == 0 ? null : bow; // the first volley is paid for: it flies whatever is in the hand now
            plugin.sched().entityLater(player, () -> volley(player, mode, power, speed, flame, punch, needed, ticket), 1L + (long) b * mode.burstDelay);
        }
    }

    private void volley(Player player, Mode mode, double power, double speed, boolean flame, int punch, String bow, long ticket) {
        if (!plugin.shots().valid(player, ticket) || player.isDead() || bow != null && !holds(player, bow)) {
            return; // died, left or put the bow away in the middle of a burst
        }
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection();
        Context c = new Context(plugin, player, mode, mode, power, ticket, 0, eye, look);
        c.flame = flame;
        c.punch = punch;
        Context muzzle = c.copy(eye.clone().add(look.clone().multiply(0.8D)), look);
        plugin.effects().run(mode.actions("on-shoot"), muzzle);
        for (int i = 0; i < mode.count; i++) {
            Vector dir;
            if (mode.fan && mode.count > 1) {
                double angle = Math.toRadians(mode.spread * (i / (mode.count - 1D) - 0.5D));
                dir = turnFlat(look, angle, eye.getYaw());
            } else {
                dir = Effects.scatter(look, mode.spread);
            }
            double v = Math.min(6D, mode.speed * speed);
            new Shot(c.copy(eye, dir), dir.multiply(v), mode.damage * power).start();
        }
    }

    /** Turn around the "up" of the player's view, so a fan stays flat on the screen. */
    private static Vector turnFlat(Vector look, double angle, float yaw) {
        double y = Math.toRadians(yaw);
        Vector right = new Vector(-Math.cos(y), 0, -Math.sin(y));
        Vector up = right.clone().crossProduct(look).normalize();
        return look.clone().rotateAroundAxis(up, angle);
    }

    private boolean holds(Player player, String unique) {
        for (ItemStack i : new ItemStack[] {player.getInventory().getItemInMainHand(), player.getInventory().getItemInOffHand()}) {
            BowState s = plugin.items().read(i);
            if (s != null && s.unique.equals(unique)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ price of a shot

    public static int level(ItemStack item, String enchant) {
        Enchantment e = Enchantment.getByKey(NamespacedKey.minecraft(enchant));
        return e == null || item == null ? 0 : item.getEnchantmentLevel(e);
    }

    /** @param take false only checks */
    private boolean pay(Player player, ItemStack item, Ammo ammo, boolean paidArrow, boolean take) {
        if (ammo.amount <= 0) {
            return true;
        }
        switch (ammo.type) {
            case FREE:
                return true;
            case MONEY: {
                Economy e = plugin.economy().resolve(ammo.currency);
                double price = e == null ? 0 : e.whole() ? Math.ceil(ammo.amount) : ammo.amount;
                return e != null && (take ? e.withdraw(player, price) : e.balance(player) >= price);
            }
            case ITEM:
                return remove(player, ammo.item, (int) ammo.amount, take);
            default:
                int need = (int) ammo.amount - (paidArrow ? 1 : 0);
                if (level(item, "infinity") > 0) {
                    return arrows(player) > 0; // like the vanilla enchantment: one arrow has to be there
                }
                return need <= 0 || remove(player, ANY_ARROW, need, take);
        }
    }

    /** Whether there is anything a bow could be drawn with. */
    public static boolean hasArrows(Player player) {
        return arrows(player) > 0;
    }

    private static int arrows(Player player) {
        int n = 0;
        for (ItemStack i : player.getInventory().getContents()) {
            if (i != null && i.getType().name().endsWith("ARROW")) {
                n += i.getAmount();
            }
        }
        return n;
    }

    private static boolean remove(Player player, String ref, int amount, boolean take) {
        ItemStack sample = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        Material material = Material.matchMaterial(ref);
        boolean anyArrow = ref.equals(ANY_ARROW);
        if (sample == null && !anyArrow && (Hooks.isCustomRef(ref) || material == null)) {
            return false; // never free because of a typo
        }
        PlayerInventory inv = player.getInventory();
        int found = 0;
        ItemStack[] all = inv.getContents();
        for (ItemStack i : all) {
            if (fits(i, sample, material, anyArrow)) {
                found += i.getAmount();
            }
        }
        if (found < amount || !take) {
            return found >= amount;
        }
        for (int slot = 0; slot < all.length && amount > 0; slot++) {
            ItemStack i = all[slot];
            if (fits(i, sample, material, anyArrow)) {
                int used = Math.min(amount, i.getAmount());
                amount -= used;
                if (used == i.getAmount()) {
                    inv.setItem(slot, null);
                } else {
                    i.setAmount(i.getAmount() - used);
                    inv.setItem(slot, i);
                }
            }
        }
        return true;
    }

    private static boolean fits(ItemStack i, ItemStack sample, Material material, boolean anyArrow) {
        if (i == null) {
            return false;
        }
        if (anyArrow) {
            return i.getType().name().endsWith("ARROW"); // the same three kinds a vanilla bow takes
        }
        // A named or custom item of the same material is somebody's treasure, not gunpowder.
        return sample != null ? i.isSimilar(sample) : i.getType() == material && !(i.hasItemMeta() && (i.getItemMeta().hasDisplayName()
                || i.getItemMeta().hasCustomModelData()));
    }

    public String amount(Ammo ammo) {
        return ammo.type == Ammo.Type.MONEY ? plugin.purchases().money(plugin.economy().resolve(ammo.currency), ammo.amount)
                : String.valueOf((int) ammo.amount);
    }

    public String itemName(Ammo ammo) {
        String key = ammo.item.toUpperCase(Locale.ROOT);
        return plugin.messages().raw("ammo-items." + key, key.toLowerCase(Locale.ROOT).replace('_', ' '));
    }

    /** Written one tick later: inside the shoot event the server still holds its own copy of the bow. */
    private void wear(Player player, BowState bow, ItemStack item) {
        if (bow.type.wear == Wear.CHARGES || ThreadLocalRandom.current().nextInt(level(item, "unbreaking") + 1) == 0) {
            plugin.items().owe(bow.unique);
            plugin.sched().entity(player, () -> settle(player, bow.unique));
        }
    }

    /**
     * Writes the shots that are owed into the bow, wherever it is in the inventory. When it is
     * not there (thrown away, put into a chest), it is done as soon as somebody holds it.
     */
    public void settle(Player player, String unique) {
        PlayerInventory inv = player.getInventory();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            ItemStack now = inv.getItem(slot);
            BowState s = plugin.items().read(now);
            if (s == null || !s.unique.equals(unique)) {
                continue;
            }
            inv.setItem(slot, plugin.items().write(now, s));
            if (s.left == 0) {
                Compat.sound(player.getLocation(), "entity.item.break", 1f, 1f);
                plugin.messages().send(player, "use.worn");
            }
            return;
        }
    }

    public static ItemStack held(Player player, EquipmentSlot slot) {
        return slot == EquipmentSlot.OFF_HAND ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
    }

    public static void hold(Player player, EquipmentSlot slot, ItemStack item) {
        if (slot == EquipmentSlot.OFF_HAND) {
            player.getInventory().setItemInOffHand(item);
        } else {
            player.getInventory().setItemInMainHand(item);
        }
    }

    /** Seconds left, 0 when ready. */
    public double cooldown(Player player, Mode mode) {
        Map<String, Long> mine = cooldowns.get(player.getUniqueId());
        Long until = mine == null ? null : mine.get(mode.id);
        return until == null ? 0D : Math.max(0D, (until - System.currentTimeMillis()) / 1000D);
    }

    public static void bar(Player player, String text) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text));
    }

    /** An answer to the player: it stays above the hotbar for a moment instead of being painted over. */
    private void say(Player player, String text) {
        quiet.put(player.getUniqueId(), System.currentTimeMillis() + 1500L);
        bar(player, text);
    }

    public boolean quiet(Player player) {
        return quiet.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    void hitFeedback(Player shooter, Mode mode) {
        String sound = plugin.getConfig().getString("effects.hit-sound", "entity.arrow.hit_player");
        if (!sound.isEmpty()) {
            shooter.playSound(shooter.getLocation(), sound.toLowerCase(Locale.ROOT), 0.5f, 1.2f);
        }
    }

    // ------------------------------------------------------------------ landing after a hook or a teleport

    void softLanding(Player player, int ticks) {
        soft.put(player.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player) {
            Long until = soft.remove(event.getEntity().getUniqueId());
            if (until != null && until > System.currentTimeMillis()) {
                event.setCancelled(true);
            }
        }
    }

    /** The player has a new id: his cooldowns go with him. */
    public boolean move(UUID from, UUID to) {
        Map<String, Long> old = cooldowns.remove(from);
        if (old != null) {
            old.forEach((id, until) -> cooldowns.computeIfAbsent(to, k -> new ConcurrentHashMap<>()).merge(id, until, Math::max));
        }
        return old != null;
    }

    /** Cooldowns stay after a quit: leaving the server must not reset them. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        soft.remove(event.getPlayer().getUniqueId());
        quiet.remove(event.getPlayer().getUniqueId());
        cooldowns.computeIfPresent(event.getPlayer().getUniqueId(), (k, v) -> {
            v.values().removeIf(until -> until < System.currentTimeMillis());
            return v.isEmpty() ? null : v;
        });
    }
}
