package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.api.TagCause;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.lang.reflect.Method;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;

/** Finds the real player behind an arrow, a wolf, a crystal or a block of TNT. */
public final class Attackers implements Listener {

    public static final class Source {
        public final Player player;
        public final TagCause cause;

        Source(Player player, TagCause cause) {
            this.player = player;
            this.cause = cause;
        }
    }

    /** Somebody has just set off a crystal, a bed or an anchor here. */
    private static final class Blast {
        final UUID player;
        final UUID crystal;
        final Location at;
        final long time = Tag.now();

        Blast(UUID player, UUID crystal, Location at) {
            this.player = player;
            this.crystal = crystal;
            this.at = at;
        }
    }

    private static final long BLAST_MILLIS = 1500L;
    private static final double BLAST_RANGE = 14D;
    private static final String[] OWNER_GETTERS = {"getCausingPlayer", "getCausingEntity", "getShooter", "getOwner", "getSource"};

    private static Method damageSource;
    private static Method causingEntity;

    static {
        try {
            damageSource = EntityDamageEvent.class.getMethod("getDamageSource");
            causingEntity = Class.forName("org.bukkit.damage.DamageSource").getMethod("getCausingEntity");
        } catch (ReflectiveOperationException ignored) {
            // before 1.20.4
        }
    }

    private final Deque<Blast> blasts = new ConcurrentLinkedDeque<>();

    /** @return the player behind the damage, or null */
    public Source of(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent) {
            Source found = of(((EntityDamageByEntityEvent) event).getDamager(), 0);
            if (found != null) {
                return event.getCause() == EntityDamageEvent.DamageCause.THORNS ? new Source(found.player, TagCause.THORNS) : found;
            }
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        Entity exploded = event instanceof EntityDamageByEntityEvent ? ((EntityDamageByEntityEvent) event).getDamager() : null;
        if (cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION || cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                && (exploded == null || exploded instanceof EnderCrystal)) { // not a creeper that happened to be near
            Blast blast = near(event.getEntity().getLocation());
            Player player = blast == null ? null : Bukkit.getPlayer(blast.player);
            if (player != null) {
                return new Source(player, TagCause.CRYSTAL);
            }
        }
        Player player = causing(event);
        return player == null ? null : new Source(player, TagCause.MAGIC);
    }

    /** @return the player behind this entity, or null */
    public Source of(Entity damager, int depth) {
        if (damager == null || depth > 4) {
            return null;
        }
        if (damager instanceof Player) {
            return new Source((Player) damager, TagCause.MELEE);
        }
        if (damager instanceof Projectile) {
            Object shooter = ((Projectile) damager).getShooter();
            if (!(shooter instanceof Player)) {
                return null;
            }
            return new Source((Player) shooter, damager instanceof ThrownPotion ? TagCause.POTION
                    : damager instanceof FishHook ? TagCause.ROD : TagCause.PROJECTILE);
        }
        if (damager instanceof TNTPrimed) {
            return as(of(((TNTPrimed) damager).getSource(), depth + 1), TagCause.TNT);
        }
        if (damager instanceof AreaEffectCloud) {
            Object thrower = ((AreaEffectCloud) damager).getSource();
            return thrower instanceof Player ? new Source((Player) thrower, TagCause.POTION) : null;
        }
        if (damager instanceof EnderCrystal) {
            for (Blast b : blasts) {
                if (damager.getUniqueId().equals(b.crystal)) {
                    Player player = Bukkit.getPlayer(b.player);
                    return player == null ? null : new Source(player, TagCause.CRYSTAL);
                }
            }
            return null;
        }
        if (damager instanceof Tameable) {
            AnimalTamer owner = ((Tameable) damager).getOwner();
            Player player = owner == null ? null : Bukkit.getPlayer(owner.getUniqueId());
            return player == null ? null : new Source(player, TagCause.PET);
        }
        if (damager instanceof LivingEntity) {
            return null; // an ordinary mob
        }
        // lightning of a trident, evoker fangs, a crossbow firework on 1.16: the getter differs per type and version
        for (String getter : OWNER_GETTERS) {
            try {
                Method m = damager.getClass().getMethod(getter);
                Object owner = m.invoke(damager);
                if (owner instanceof Player) {
                    return new Source((Player) owner, getter.equals("getShooter") ? TagCause.PROJECTILE : TagCause.MAGIC);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // this type has no such getter
            }
        }
        return null;
    }

    private static Source as(Source source, TagCause cause) {
        return source == null ? null : new Source(source.player, cause);
    }

    /** DamageSource.getCausingEntity of 1.20.4+: covers what is not known by type. */
    private static Player causing(EntityDamageEvent event) {
        if (damageSource == null || causingEntity == null) {
            return null;
        }
        try {
            Object entity = causingEntity.invoke(damageSource.invoke(event));
            return entity instanceof Player ? (Player) entity : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private Blast near(Location at) {
        long now = Tag.now();
        blasts.removeIf(b -> now - b.time > BLAST_MILLIS);
        Blast best = null;
        double bestDistance = BLAST_RANGE * BLAST_RANGE;
        for (Blast b : blasts) {
            if (b.at.getWorld() == at.getWorld() && b.at.distanceSquared(at) <= bestDistance) {
                best = b;
                bestDistance = b.at.distanceSquared(at);
            }
        }
        return best;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalHit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof EnderCrystal) {
            Source source = of(event.getDamager(), 0);
            if (source != null) {
                remember(new Blast(source.player.getUniqueId(), event.getEntity().getUniqueId(), event.getEntity().getLocation()));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) {
            return;
        }
        Material type = event.getClickedBlock().getType();
        World.Environment world = event.getClickedBlock().getWorld().getEnvironment();
        if (type == Material.RESPAWN_ANCHOR ? world != World.Environment.NETHER
                : type.name().endsWith("_BED") && world != World.Environment.NORMAL) { // elsewhere they do not explode
            remember(new Blast(event.getPlayer().getUniqueId(), null, event.getClickedBlock().getLocation()));
        }
    }

    private void remember(Blast blast) {
        long now = Tag.now();
        blasts.removeIf(b -> now - b.time > BLAST_MILLIS);
        blasts.addFirst(blast);
    }
}
