package me.tearsmilk.clanfy.play;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectTypeCategory;

import java.util.Collection;
import java.util.UUID;

/** Members of a clan do not hurt each other, unless the leader has allowed it. */
public final class Peace implements Listener {

    private final ClanFyPlugin plugin;

    public Peace(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** The player behind it: who has shot, thrown, lit it, or whose animal it is. */
    private static UUID behind(Object source) {
        for (int i = 0; i < 4 && source != null; i++) {
            if (source instanceof Player p) {
                return p.getUniqueId();
            }
            source = source instanceof Projectile x ? x.getShooter() : source instanceof TNTPrimed x ? x.getSource() : source instanceof AreaEffectCloud x ? x.getSource()
                    : source instanceof Tameable x ? x.getOwner() : null;
        }
        return source instanceof AnimalTamer t ? t.getUniqueId() : null;
    }

    private boolean friends(UUID a, Entity victim) {
        if (a == null || !(victim instanceof Player) || a.equals(victim.getUniqueId())) {
            return false;
        }
        Clan c = plugin.book().of(a);
        return c != null && !c.friendly() && c.has(victim.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        UUID who = behind(e.getDamager());
        who = who != null ? who : behind(e.getDamageSource().getCausingEntity()); // for example who has blown up a crystal
        if (friends(who, e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFire(EntityCombustByEntityEvent e) {
        if (friends(behind(e.getCombuster()), e.getEntity())) {
            e.setCancelled(true);
        }
    }

    private static boolean harmful(Collection<PotionEffect> effects) {
        return effects.stream().anyMatch(x -> x.getType().getCategory() == PotionEffectTypeCategory.HARMFUL);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        UUID who = harmful(e.getPotion().getEffects()) ? behind(e.getPotion()) : null;
        if (who != null) {
            for (LivingEntity v : e.getAffectedEntities()) {
                if (friends(who, v)) {
                    e.setIntensity(v, 0);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        AreaEffectCloud cloud = e.getEntity();
        Collection<PotionEffect> own = cloud.getCustomEffects();
        if (harmful(own) || cloud.getBasePotionType() != null && harmful(cloud.getBasePotionType().getPotionEffects())) {
            UUID who = behind(cloud);
            e.getAffectedEntities().removeIf(v -> friends(who, v));
        }
    }
}
