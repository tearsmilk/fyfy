package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Decides who a totem may hit. Every hostile ability deals its damage through
 * the normal damage event, so region flags (WorldGuard pvp), teams of other
 * plugins and duels are respected without knowing any of those plugins.
 */
public final class Combat implements Listener {

    private static final class Probe {
        Entity target;
        Entity damager;
        boolean allowed;
    }

    private final TotemsFyPlugin plugin;
    private final ThreadLocal<Probe> probe = new ThreadLocal<>();

    public Combat(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** True while a totem ability is dealing damage on this thread (stops thorns loops). */
    public boolean active() {
        return probe.get() != null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageByEntityEvent event) {
        Probe p = probe.get();
        if (p != null && event.getEntity().equals(p.target) && event.getDamager().equals(p.damager)) {
            p.allowed = !event.isCancelled();
        }
    }

    /** @return false when some plugin forbade the hit; nothing else may be done to the target then. */
    public boolean hurt(Player owner, LivingEntity target, double damage) {
        Probe outer = probe.get();
        Probe p = new Probe();
        p.target = target;
        p.damager = owner;
        probe.set(p);
        try {
            target.setNoDamageTicks(0);
            target.damage(Math.max(0.01D, damage), owner);
        } finally {
            if (outer == null) {
                probe.remove();
            } else {
                probe.set(outer);
            }
        }
        return p.allowed;
    }

    /** Hostile entities near the location, nearest first. */
    public List<LivingEntity> enemies(Player owner, Location at, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (e instanceof LivingEntity && e.getLocation().distanceSquared(at) <= radius * radius
                    && isEnemy(owner, (LivingEntity) e)) {
                out.add((LivingEntity) e);
            }
        }
        out.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(at)));
        return out;
    }

    private boolean isEnemy(Player owner, LivingEntity e) {
        if (e.equals(owner) || e.isDead() || e instanceof ArmorStand || e.hasMetadata("NPC")) {
            return false;
        }
        if (e instanceof Player) {
            Player p = (Player) e;
            return plugin.getConfig().getBoolean("abilities.hit-players", true)
                    && p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR
                    && !sameTeam(owner, p);
        }
        if (plugin.summons().isOwnedBy(e, owner)
                || e instanceof Tameable && ((Tameable) e).isTamed()) {
            return false;
        }
        switch (plugin.getConfig().getString("abilities.hit-mobs", "MONSTERS").toUpperCase(java.util.Locale.ROOT)) {
            case "NONE":
                return false;
            case "ALL":
                return true;
            default:
                return e instanceof Monster || e instanceof Slime || e instanceof Flying || e instanceof Hoglin
                        || e instanceof Shulker || e instanceof Mob && owner.equals(((Mob) e).getTarget());
        }
    }

    private static boolean sameTeam(Player a, Player b) {
        try {
            Team team = a.getScoreboard().getEntryTeam(a.getName());
            return team != null && !team.allowFriendlyFire() && team.hasEntry(b.getName());
        } catch (RuntimeException e) {
            return false; // Folia has no scoreboard API
        }
    }
}
