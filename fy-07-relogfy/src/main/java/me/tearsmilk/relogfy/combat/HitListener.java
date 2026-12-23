package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.api.TagCause;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Turns hits of every kind into combat. */
public final class HitListener implements Listener {

    /** Both the old enum-like names and the keys used since 1.20.5. */
    private static final Set<String> HARMFUL = new HashSet<>(Arrays.asList("SLOW", "SLOWNESS", "SLOW_DIGGING", "MINING_FATIGUE",
            "HARM", "INSTANT_DAMAGE", "CONFUSION", "NAUSEA", "BLINDNESS", "HUNGER", "WEAKNESS", "POISON", "WITHER", "LEVITATION",
            "UNLUCK", "BAD_LUCK", "DARKNESS", "INFESTED", "OOZING", "WEAVING", "WIND_CHARGED"));

    private final RelogFyPlugin plugin;

    public HitListener(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Entity victim = event.getEntity();
        Settings s = plugin.settings();
        if (victim instanceof Player) {
            Player player = (Player) victim;
            Attackers.Source source = plugin.attackers().of(event);
            if (source != null) {
                plugin.combat().fight(player, source.player, source.cause);
            } else if (!s.mobs.equals("none") && event instanceof EntityDamageByEntityEvent && !player.hasMetadata("NPC")) {
                Entity mob = ((EntityDamageByEntityEvent) event).getDamager();
                if (mob instanceof Projectile && ((Projectile) mob).getShooter() instanceof Entity) {
                    mob = (Entity) ((Projectile) mob).getShooter();
                }
                if (mob instanceof Mob) {
                    plugin.combat().tag(player, null, null, TagCause.MOB, 0);
                }
            }
        } else if (s.mobs.equals("any") && victim instanceof Mob && !plugin.bodies().isBody(victim)
                && event instanceof EntityDamageByEntityEvent) {
            Attackers.Source source = plugin.attackers().of(event);
            if (source != null && source.cause != TagCause.PET) {
                plugin.sched().run(source.player, () -> plugin.combat().tag(source.player, null, null, TagCause.MOB, 0));
            }
        }
    }

    /** Rods, snowballs and eggs do no damage, on many versions there is no damage event at all. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent event) {
        Projectile p = event.getEntity();
        if (!(event.getHitEntity() instanceof Player) || !(p.getShooter() instanceof Player)
                || !(p instanceof FishHook || p instanceof Snowball || p instanceof Egg)) {
            return;
        }
        plugin.combat().fight((Player) event.getHitEntity(), (Player) p.getShooter(),
                p instanceof FishHook ? TagCause.ROD : TagCause.PROJECTILE);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPull(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && event.getCaught() instanceof Player) {
            plugin.combat().fight((Player) event.getCaught(), event.getPlayer(), TagCause.ROD);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player) || !harmful(event.getPotion().getEffects())) {
            return;
        }
        for (LivingEntity hit : event.getAffectedEntities()) {
            if (hit instanceof Player && event.getIntensity(hit) > 0D) {
                plugin.combat().fight((Player) hit, (Player) event.getPotion().getShooter(), TagCause.POTION);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent event) {
        if (!(event.getEntity().getSource() instanceof Player) || !harmfulCloud(event)) {
            return;
        }
        for (LivingEntity hit : event.getAffectedEntities()) {
            if (hit instanceof Player) {
                plugin.combat().fight((Player) hit, (Player) event.getEntity().getSource(), TagCause.POTION);
            }
        }
    }

    private static boolean harmfulCloud(AreaEffectCloudApplyEvent event) {
        if (harmful(event.getEntity().getCustomEffects())) {
            return true;
        }
        try {
            // PotionData became PotionType in 1.20.2; both names contain the effect
            Object base;
            try {
                base = org.bukkit.entity.AreaEffectCloud.class.getMethod("getBasePotionType").invoke(event.getEntity());
            } catch (NoSuchMethodException e) {
                Object data = org.bukkit.entity.AreaEffectCloud.class.getMethod("getBasePotionData").invoke(event.getEntity());
                base = data.getClass().getMethod("getType").invoke(data);
            }
            String name = base == null ? "" : ((Enum<?>) base).name().replace("STRONG_", "").replace("LONG_", "");
            return HARMFUL.contains(name) || name.equals("TURTLE_MASTER");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean harmful(Collection<PotionEffect> effects) {
        for (PotionEffect e : effects) {
            PotionEffectType type = e.getType();
            if (HARMFUL.contains(type.getName().toUpperCase(Locale.ROOT).replace("MINECRAFT:", ""))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ newbie protection

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onNewbieDamage(EntityDamageByEntityEvent event) {
        if (plugin.settings().newbieMinutes <= 0 || !(event.getEntity() instanceof Player)) {
            return;
        }
        Attackers.Source source = plugin.attackers().of(event);
        if (source != null && !source.player.equals(event.getEntity()) && isProtected(source.player, (Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onNewbieSplash(PotionSplashEvent event) {
        if (plugin.settings().newbieMinutes <= 0 || !(event.getPotion().getShooter() instanceof Player)
                || !harmful(event.getPotion().getEffects())) {
            return;
        }
        Player thrower = (Player) event.getPotion().getShooter();
        for (LivingEntity hit : event.getAffectedEntities()) {
            if (hit instanceof Player && !hit.equals(thrower) && isProtected(thrower, (Player) hit)) {
                event.setIntensity(hit, 0D);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onNewbieCloud(AreaEffectCloudApplyEvent event) {
        if (plugin.settings().newbieMinutes <= 0 || !(event.getEntity().getSource() instanceof Player) || !harmfulCloud(event)) {
            return;
        }
        Player thrower = (Player) event.getEntity().getSource();
        List<LivingEntity> hit = event.getAffectedEntities();
        hit.removeIf(e -> e instanceof Player && !e.equals(thrower) && isProtected(thrower, (Player) e));
    }

    private boolean isProtected(Player attacker, Player victim) {
        int own = plugin.newbies().minutesLeft(attacker.getUniqueId());
        if (own > 0) {
            hint(attacker, "tag.newbie-self", own);
            return true;
        }
        int other = plugin.newbies().minutesLeft(victim.getUniqueId());
        if (other > 0) {
            hint(attacker, "tag.newbie-other", other);
            return true;
        }
        return false;
    }

    private void hint(Player to, String path, int minutes) {
        if (plugin.throttle(to, path, 2000L)) {
            plugin.messages().send(to, path, "time", String.valueOf(minutes));
        }
    }
}
