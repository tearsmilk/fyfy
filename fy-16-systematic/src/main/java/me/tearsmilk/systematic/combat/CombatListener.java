package me.tearsmilk.systematic.combat;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.block.Crafter;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Throwing the combat items, what they do where they land, and that they are nothing else. */
public final class CombatListener implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final Plugin plugin;
    private final CombatItems items;
    /** Player, then item id: when he may throw the next one, milliseconds of the clock. */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    public CombatListener(Plugin plugin, CombatItems items) {
        this.plugin = plugin;
        this.items = items;
    }

    private void bar(Player p, String path, String... values) {
        String raw = items.messages().raw(path, "");
        if (!raw.isEmpty()) {
            p.sendActionBar(LEGACY.deserialize(Messages.format(p, raw, values)));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onThrow(PlayerLaunchProjectileEvent e) {
        CombatItem item = items.of(e.getItemStack());
        if (item == null) {
            if (CombatItems.is(e.getItemStack())) { // taken out of the file: it does nothing any more
                e.setShouldConsume(false);
                e.setCancelled(true);
            }
            return;
        }
        Player p = e.getPlayer();
        if (!items.allowedAt(p.getLocation())) {
            e.setShouldConsume(false);
            e.setCancelled(true);
            bar(p, "bar.area");
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, Long> mine = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        long until = mine.getOrDefault(item.id(), 0L);
        if (now < until) {
            e.setShouldConsume(false);
            e.setCancelled(true);
            bar(p, "bar.cooldown", "seconds", String.valueOf(Math.max(1, (until - now + 999) / 1000)));
            return;
        }
        if (item.cooldown() > 0) {
            mine.put(item.id(), now + item.cooldown() * 1000L);
            p.setCooldown(CombatItems.group(item), item.cooldown() * 20);
        }
        e.getProjectile().getPersistentDataContainer().set(CombatItems.MARK, PersistentDataType.STRING, item.id());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHit(ProjectileHitEvent e) {
        Projectile ball = e.getEntity();
        CombatItem item = items.get(ball.getPersistentDataContainer().get(CombatItems.MARK, PersistentDataType.STRING));
        if (item == null || !(ball.getShooter() instanceof Player thrower)) {
            return;
        }
        Entity direct = e.getHitEntity();
        Location at = direct != null ? direct.getLocation() : ball.getLocation();
        at.getWorld().spawnParticle(Particle.SNOWFLAKE, at.clone().add(0, 1, 0), 60, item.radius() / 3, 0.6, item.radius() / 3, 0.05);
        at.getWorld().spawnParticle(Particle.ITEM_SNOWBALL, at.clone().add(0, 1, 0), 30, 0.6, 0.4, 0.6, 0.1);
        at.getWorld().playSound(at, "block.powder_snow.break", SoundCategory.PLAYERS, 1f, 0.8f);
        Set<Player> fought = new LinkedHashSet<>();
        if (direct instanceof LivingEntity target && item.damage() > 0 && may(thrower, target)) {
            DamageSource source = DamageSource.builder(DamageType.INDIRECT_MAGIC).withCausingEntity(thrower).withDirectEntity(ball).build();
            target.damage(item.damage(), source); // magic: armor does not take any of it
            if (target instanceof Player tp) {
                fought.add(tp);
            }
        }
        if (item.effectSeconds() > 0 && item.radius() > 0) {
            for (LivingEntity near : at.getWorld().getNearbyLivingEntities(at, item.radius())) {
                if (near.getLocation().distanceSquared(at) <= item.radius() * item.radius() && may(thrower, near)) {
                    near.addPotionEffect(new PotionEffect(item.effect(), item.effectSeconds() * 20, item.amplifier()));
                    if (near instanceof Player np) {
                        fought.add(np);
                    }
                }
            }
        }
        if (item.combatTag() && !fought.isEmpty()) {
            for (Player p : fought) {
                Soft.tag(p, thrower, item.combatSeconds());
            }
            Soft.tag(thrower, fought.iterator().next(), item.combatSeconds());
        }
    }

    /** Whether the thrower may hit or slow him here. */
    private boolean may(Player thrower, LivingEntity target) {
        if (target.equals(thrower) || target.isDead() || !items.allowedAt(target.getLocation())) {
            return false;
        }
        if (target instanceof Player p) {
            if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
                return false;
            }
            Boolean pvp = p.getWorld().getGameRuleValue(GameRule.PVP);
            if (pvp != null && !pvp || !p.getWorld().getPVP()) {
                return false;
            }
            return !Soft.sameClan(thrower.getUniqueId(), p.getUniqueId()) && Soft.pvp(thrower, p.getLocation());
        }
        return true;
    }

    // ---------------------------------------------------------------- they are nothing else

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix()) {
            if (CombatItems.is(i)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Crafter c) {
            for (ItemStack i : c.getInventory().getContents()) {
                if (CombatItems.is(i)) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
    }

    /** A dispenser would throw it without any cooldown: it does not. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDispense(BlockDispenseEvent e) {
        if (CombatItems.is(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        refresh(e.getPlayer());
        for (org.bukkit.NamespacedKey k : items.recipes()) {
            e.getPlayer().discoverRecipe(k);
        }
        Map<String, Long> mine = cooldowns.get(e.getPlayer().getUniqueId());
        if (mine != null) {
            long now = System.currentTimeMillis();
            mine.forEach((id, until) -> {
                CombatItem item = items.get(id);
                if (item != null && until > now) {
                    e.getPlayer().setCooldown(CombatItems.group(item), (int) ((until - now) / 50));
                }
            });
        }
    }

    /** His combat items look as the files say now. */
    public void refresh(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) {
            if (items.of(all[i]) != null) {
                ItemStack before = all[i].clone();
                ItemStack now = items.render(all[i]);
                if (!before.equals(now)) {
                    inv.setItem(i, now);
                }
            }
        }
    }
}
