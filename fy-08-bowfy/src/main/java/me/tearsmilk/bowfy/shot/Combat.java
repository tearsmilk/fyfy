package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Decides who may be hit. All damage goes through the normal damage event with the
 * shooter as the damager, so region flags, teams of other plugins and duels are
 * respected without knowing any of those plugins.
 */
public final class Combat implements Listener {

    /** What came out of one hit. */
    static final class Result {
        final boolean allowed;
        final double dealt;

        Result(boolean allowed, double dealt) {
            this.allowed = allowed;
            this.dealt = dealt;
        }
    }

    private static final class Probe {
        Entity target;
        Entity damager;
        boolean seen;
        boolean allowed;
        double dealt;
    }

    private static final Result NO = new Result(false, 0D);

    private final BowFyPlugin plugin;
    private final ThreadLocal<Probe> probe = new ThreadLocal<>();
    private final ThreadLocal<Player> exploding = new ThreadLocal<>();

    public Combat(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    @SuppressWarnings("deprecation")
    public void onDamage(EntityDamageByEntityEvent event) {
        Probe p = probe.get();
        if (p == null || !event.getEntity().equals(p.target) || !event.getDamager().equals(p.damager)) {
            return;
        }
        p.seen = true;
        double absorbed = event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)
                ? event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) : 0D;
        boolean shield = event.isApplicable(EntityDamageEvent.DamageModifier.BLOCKING)
                && event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) < 0D && event.getFinalDamage() <= 0D;
        p.allowed = !event.isCancelled() && !shield;
        p.dealt = p.allowed ? Math.max(0D, event.getFinalDamage() - absorbed) : 0D;
    }

    /** The shooter is never hurt by the own explosion, also when it breaks blocks. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onOwnBlast(EntityDamageEvent event) {
        if (event.getEntity().equals(exploding.get())) {
            event.setCancelled(true);
        }
    }

    /** A real explosion that breaks blocks. Region plugins see it as made by the player. */
    void blast(Player owner, Location at, float power) {
        exploding.set(owner);
        try {
            at.getWorld().createExplosion(at, power, false, true, owner);
        } finally {
            exploding.remove();
        }
    }

    Result hurt(Player owner, LivingEntity target, double damage) {
        if (!plugin.sched().owns(owner) || !plugin.sched().owns(target)) {
            return NO;
        }
        int rest = target.getNoDamageTicks();
        if (rest > Math.max(20, target.getMaximumNoDamageTicks())) {
            return NO; // longer than any hit leaves behind: somebody protects this one on purpose
        }
        Probe outer = probe.get();
        Probe p = new Probe();
        p.target = target;
        p.damager = owner;
        probe.set(p);
        try {
            target.setNoDamageTicks(0);
            target.damage(Math.max(0.01D, damage), owner);
            if (!p.seen && target instanceof EnderDragon) {
                hurtOldDragon(owner, (EnderDragon) target, damage);
            }
        } finally {
            if (outer == null) {
                probe.remove();
            } else {
                probe.set(outer);
            }
        }
        if (!p.allowed && !target.isDead()) {
            target.setNoDamageTicks(rest); // a refused hit must not open the target for others
        }
        return new Result(p.allowed, p.dealt);
    }

    /**
     * Old versions take no damage on the dragon itself, only on its parts, and the API passes
     * a hit on a part to the dragon. The same event and the same body formula are used here.
     */
    @SuppressWarnings("deprecation")
    private static void hurtOldDragon(Player owner, EnderDragon dragon, double damage) {
        if (dragon.isInvulnerable() || dragon.isDead() || dragon.getHealth() <= 0D
                || dragon.getPhase() == EnderDragon.Phase.DYING) {
            return;
        }
        EntityDamageByEntityEvent event = new EntityDamageByEntityEvent(owner, dragon,
                EntityDamageEvent.DamageCause.ENTITY_ATTACK, damage / 4D + Math.min(damage, 1D));
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }
        double left = dragon.getHealth() - event.getFinalDamage();
        if (left > 0D) {
            dragon.setHealth(Math.min(left, dragon.getHealth()));
            dragon.playEffect(EntityEffect.HURT);
        } else {
            dragon.setHealth(1D);
            dragon.setPhase(EnderDragon.Phase.DYING); // the game's own death with all its light
        }
    }

    /** Living entities near the location, nearest first. */
    List<LivingEntity> near(Player owner, Location at, double radius, Mode.Hits who) {
        if (!plugin.sched().ownsAround(at, radius)) {
            return Collections.emptyList();
        }
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (e instanceof LivingEntity && middle((LivingEntity) e).distanceSquared(at) <= (radius + 0.5D) * (radius + 0.5D)
                    && matches(owner, (LivingEntity) e, who)) {
                out.add((LivingEntity) e);
            }
        }
        out.sort(Comparator.comparingDouble(e -> middle(e).distanceSquared(at)));
        return out;
    }

    static Location middle(LivingEntity e) {
        return e.getLocation().add(0, e.getHeight() / 2, 0);
    }

    boolean matches(Player owner, LivingEntity e, Mode.Hits who) {
        return who != Mode.Hits.ALLIES && isEnemy(owner, e) || who != Mode.Hits.ENEMIES && isAlly(owner, e);
    }

    boolean isEnemy(Player owner, LivingEntity e) {
        if (e.equals(owner) || e.isDead() || e instanceof ArmorStand || e.hasMetadata("NPC")
                || e.equals(owner.getVehicle()) || owner.getPassengers().contains(e)) {
            return false;
        }
        if (e instanceof Player) {
            Player p = (Player) e;
            return plugin.getConfig().getBoolean("combat.hit-players", true) && owner.canSee(p)
                    && p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR
                    && !(sameTeam(owner, p) && !friendlyFire(owner));
        }
        if (e instanceof Tameable && ((Tameable) e).isTamed()
                && (owner.equals(((Tameable) e).getOwner()) || !plugin.getConfig().getBoolean("combat.hit-pets", false))) {
            return false;
        }
        switch (plugin.getConfig().getString("combat.hit-mobs", "ALL").toUpperCase(Locale.ROOT)) {
            case "NONE":
                return false;
            case "MONSTERS":
                return e instanceof Monster || e instanceof Slime || e instanceof Flying || e instanceof Hoglin
                        || e instanceof Shulker || e instanceof EnderDragon || e instanceof Mob && owner.equals(((Mob) e).getTarget());
            default:
                return true;
        }
    }

    boolean isAlly(Player owner, LivingEntity e) {
        if (e.equals(owner) || e.isDead()) {
            return false;
        }
        if (e instanceof Player) {
            return ((Player) e).getGameMode() != GameMode.SPECTATOR && !e.hasMetadata("NPC") && owner.canSee((Player) e)
                    && (plugin.getConfig().getString("combat.allies", "EVERYONE").equalsIgnoreCase("EVERYONE")
                    || sameTeam(owner, (Player) e));
        }
        return e instanceof Tameable && owner.equals(((Tameable) e).getOwner());
    }

    private static Team team(Player p) {
        try {
            return p.getScoreboard().getEntryTeam(p.getName());
        } catch (RuntimeException e) {
            return null; // Folia has no scoreboard API
        }
    }

    private static boolean sameTeam(Player a, Player b) {
        Team team = team(a);
        return team != null && team.hasEntry(b.getName());
    }

    private static boolean friendlyFire(Player a) {
        Team team = team(a);
        return team == null || team.allowFriendlyFire();
    }
}
