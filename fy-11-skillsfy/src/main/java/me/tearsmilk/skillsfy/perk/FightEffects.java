package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** Blows and arrows. Damage of a perk is damage by the player, so protection and other plugins see it like any other. */
final class FightEffects {

    private FightEffects() {
    }

    static final class Damage extends Effect {
        private final Scale percent;

        Damage(Params p) {
            percent = p.scale("percent", null);
        }

        @Override
        double strike(Live l, Act a) {
            return l.v(percent) * a.factor;
        }
    }

    static final class Bleed extends Effect {
        private final Scale chance;
        private final Scale damage;
        private final Scale time;

        Bleed(Params p) {
            chance = p.scale("chance", 100D);
            damage = p.scale("damage", null);
            time = p.scale("time", null);
        }

        @Override
        void hit(Live l, Act a, double done) {
            if (!a.roll(l.v(chance))) {
                return;
            }
            String key = a.player.getUniqueId() + " " + a.target.getUniqueId();
            Wound w = l.module.wounds.get(key);
            boolean more = w != null;
            w = more ? w : new Wound();
            w.left = (int) Math.min(30, l.v(time));
            w.damage = Math.max(more ? w.damage : 0, l.v(damage) * a.factor);
            if (!more && w.left > 0) {
                l.module.wounds.put(key, w);
                drop(l, a.player, a.target, w, key);
            }
        }

        private void drop(Live l, Player p, LivingEntity t, Wound w, String key) {
            l.module.plugin().sched().entityLater(t, () -> {
                if (w.left-- <= 0 || t.isDead() || !t.isValid() || !p.isOnline() || !l.module.damage(t, p, w.damage)) {
                    l.module.wounds.remove(key);
                    return;
                }
                Location at = t.getLocation().add(0, t.getHeight() * 0.6, 0);
                at.getWorld().spawnParticle(Compat.particle("block") == null ? Particle.valueOf("BLOCK_CRACK") : Compat.particle("block"), at, 8, 0.2, 0.3, 0.2, 0,
                        Material.REDSTONE_BLOCK.createBlockData());
                drop(l, p, t, w, key);
            }, 20);
        }
    }

    /** One bleeding; a new blow makes it last longer, not stronger. */
    static final class Wound {
        volatile int left;
        volatile double damage;
    }

    static final class HitEffect extends Effect {
        private final PotionEffectType type;
        private final Scale level;
        private final Scale time;
        private final Scale chance;

        HitEffect(Params p) {
            type = effect(p);
            level = p.scale("level", 1D);
            time = p.scale("time", null);
            chance = p.scale("chance", 100D);
        }

        @Override
        void hit(Live l, Act a, double damage) {
            if (a.roll(l.v(chance))) {
                a.target.addPotionEffect(new PotionEffect(type, (int) Math.max(1, l.v(time) * 20), Math.max(0, (int) l.v(level) - 1)));
            }
        }
    }

    static PotionEffectType effect(Params p) {
        String name = p.text("effect", null);
        PotionEffectType t = Compat.effect(name);
        if (t == null) {
            throw new IllegalArgumentException("effect: there is no \"" + name.toLowerCase(Locale.ROOT) + "\"");
        }
        return t;
    }

    /** Whom an effect around the player may touch: no pets, no players where they cannot be hit. */
    static boolean enemy(PerkModule m, Player p, Entity e) {
        if (!(e instanceof LivingEntity) || e == p || e.isDead() || e.getType().name().equals("ARMOR_STAND") || e.hasMetadata("NPC")) {
            return false;
        }
        if (e instanceof Player) {
            return m.pvp() > 0 && p.getWorld().getPVP() && m.plugin().sched().owns(e);
        }
        if (e instanceof org.bukkit.entity.Tameable && ((org.bukkit.entity.Tameable) e).isTamed()) {
            return false;
        }
        return !(e instanceof org.bukkit.entity.AbstractVillager) && m.plugin().sched().owns(e);
    }

    static final class Cleave extends Effect {
        private final Scale percent;
        private final Scale radius;

        Cleave(Params p) {
            percent = p.scale("percent", null);
            radius = p.scale("radius", 3D);
        }

        @Override
        void hit(Live l, Act a, double damage) {
            if (a.shot) {
                return;
            }
            double r = Math.min(8, l.v(radius));
            for (Entity e : a.target.getNearbyEntities(r, r, r)) {
                if (enemy(l.module, a.player, e)) {
                    l.module.damage((LivingEntity) e, a.player, damage * l.v(percent) / 100 * (e instanceof Player ? l.module.pvp() : 1));
                }
            }
            Location at = a.target.getLocation().add(0, 1, 0);
            at.getWorld().spawnParticle(Particle.SWEEP_ATTACK, at, 3, r / 3, 0.2, r / 3, 0);
        }
    }

    static final class Knock extends Effect {
        private final Scale strength;

        Knock(Params p) {
            strength = p.scale("strength", null);
        }

        @Override
        void hit(Live l, Act a, double damage) {
            LivingEntity t = a.target;
            Vector away = a.player.getLocation().getDirection().setY(0);
            if (away.lengthSquared() > 0.001) {
                double k = l.v(strength) * a.factor * (1 - Math.max(0, Compat.attribute(t, "KNOCKBACK_RESISTANCE")));
                away.normalize().multiply(k).setY(0.15 * Math.min(1, k));
                l.module.plugin().sched().entity(t, () -> t.setVelocity(t.getVelocity().add(away))); // after the push of the blow itself
            }
        }
    }

    static final class Dodge extends Effect {
        private final Scale chance;

        Dodge(Params p) {
            chance = p.scale("chance", null);
        }

        @Override
        double hurt(Live l, Act a) {
            return a.target != null && a.roll(l.v(chance)) ? 1000 : 0;
        }
    }

    static final class Guard extends Effect {
        private final Scale percent;

        Guard(Params p) {
            percent = p.scale("percent", null);
        }

        @Override
        double hurt(Live l, Act a) {
            return l.v(percent) * a.factor;
        }
    }

    static final class Reflect extends Effect {
        private final Scale percent;

        Reflect(Params p) {
            percent = p.scale("percent", null);
        }

        @Override
        void wound(Live l, Act a, double damage) {
            l.module.damage(a.target, a.player, damage * l.v(percent) / 100 * a.factor);
        }
    }

    static final class LastStand extends Effect {
        private final Scale health;
        private final Scale wait;

        LastStand(Params p) {
            health = p.scale("health", 2D);
            wait = p.scale("wait", 600D);
        }

        @Override
        boolean death(Live l, Act a) {
            long now = System.currentTimeMillis();
            State s = l.module.state(a.player);
            if (s.pool.wait(l.perk.id(), now) > 0) {
                return false;
            }
            s.pool.cooldown(l.perk.id(), (long) (l.v(wait) * 1000), now);
            a.player.setHealth(Math.max(1, Math.min(l.v(health), Compat.attribute(a.player, "MAX_HEALTH"))));
            a.player.setFireTicks(0);
            Location at = a.player.getLocation().add(0, 1, 0);
            at.getWorld().spawnParticle(Compat.particle("totem_of_undying"), at, 40, 0.4, 0.8, 0.4, 0.3);
            Compat.sound(at, "item.totem.use", 0.6f, 1.3f);
            l.module.plugin().messages().send(a.player, "perk.last-stand", "perk", l.perk.name);
            return true;
        }
    }

    static final class Shock extends Effect {
        private final Scale damage;
        private final Scale radius;
        private final Scale knock;

        Shock(Params p) {
            damage = p.scale("damage", null);
            radius = p.scale("radius", 4D);
            knock = p.scale("knock", 0.5);
        }

        @Override
        void use(Live l, Act a) {
            double r = Math.min(12, l.v(radius));
            Location at = a.player.getLocation();
            for (Entity e : a.player.getNearbyEntities(r, 2.5, r)) {
                if (!enemy(l.module, a.player, e) || e.getLocation().distance(at) > r) {
                    continue;
                }
                double k = e instanceof Player ? l.module.pvp() : 1;
                if (l.module.damage((LivingEntity) e, a.player, l.v(damage) * k)) {
                    Vector v = e.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (v.lengthSquared() > 0.001) {
                        e.setVelocity(v.normalize().multiply(l.v(knock) * k).setY(0.35 * k));
                    }
                }
            }
            Particle dust = Compat.particle("block") == null ? Particle.valueOf("BLOCK_CRACK") : Compat.particle("block");
            Material under = at.getBlock().getRelative(0, -1, 0).getType();
            for (int i = 0; i < 24; i++) {
                double w = i * Math.PI / 12;
                at.getWorld().spawnParticle(dust, at.clone().add(Math.cos(w) * r * 0.7, 0.1, Math.sin(w) * r * 0.7), 4, 0.2, 0.1, 0.2, 0,
                        (under.isBlock() && !under.isAir() ? under : Material.STONE).createBlockData());
            }
            Compat.sound(at, "entity.generic.explode", 0.5f, 1.4f);
        }
    }

    static final class ArrowSpeed extends Effect {
        private final Scale percent;

        ArrowSpeed(Params p) {
            percent = p.scale("percent", null);
        }

        @Override
        void shoot(Live l, Act a, EntityShootBowEvent e) {
            e.getProjectile().setVelocity(e.getProjectile().getVelocity().multiply(1 + l.v(percent) / 100));
        }
    }

    /** The arrow stays in the quiver, so the one that flies cannot be picked up. */
    static final class ArrowSave extends Effect {
        /** Since 1.20.5 a bow takes the ammunition before it asks. Versions: "1.20.4-R0.1-SNAPSHOT", "26.3.build.31-stable" */
        static boolean paidBefore(String version) {
            String[] v = version.split("[^0-9]+");
            int major = Integer.parseInt(v[0]);
            int minor = v.length > 1 ? Integer.parseInt(v[1]) : 0;
            int patch = v.length > 2 && version.matches("\\d+\\.\\d+\\.\\d+.*") ? Integer.parseInt(v[2]) : 0;
            return major > 1 || minor > 20 || minor == 20 && patch >= 5;
        }

        private final Scale chance;

        ArrowSave(Params p) {
            chance = p.scale("chance", null);
        }

        private static int count(Player p, ItemStack like) {
            int n = 0;
            for (ItemStack i : p.getInventory().getContents()) {
                n += i != null && i.isSimilar(like) ? i.getAmount() : 0;
            }
            return n;
        }

        @Override
        void shoot(Live l, Act a, EntityShootBowEvent e) {
            if (e.getBow() == null || e.getBow().getType() != Material.BOW || !(e.getProjectile() instanceof AbstractArrow) || !e.shouldConsumeItem()
                    || e.getBow().containsEnchantment(Enchantment.ARROW_INFINITE)) {
                return;
            }
            if (a.roll(l.v(chance))) {
                AbstractArrow arrow = (AbstractArrow) e.getProjectile();
                boolean paid = arrow.getPickupStatus() == AbstractArrow.PickupStatus.ALLOWED;
                e.setConsumeItem(false);
                arrow.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
                ItemStack used = e.getConsumable();
                if (!paidBefore(org.bukkit.Bukkit.getBukkitVersion()) || !paid || used == null || used.getType().isAir()) {
                    l.module.plugin().sched().entity(a.player, a.player::updateInventory);
                    return;
                }
                // since 1.20.5 the arrow is taken before this event and setConsumeItem does nothing: it goes back into the quiver
                ItemStack one = used.clone();
                one.setAmount(1);
                int had = count(a.player, one);
                l.module.plugin().sched().entity(a.player, () -> {
                    if (!e.isCancelled() && count(a.player, one) <= had) { // more now: this server gave it back itself
                        a.player.getInventory().addItem(one).values().forEach(x -> a.player.getWorld().dropItem(a.player.getLocation(), x));
                    }
                });
            }
        }
    }

    static final class Volley extends Effect {
        private final Scale arrows;
        private final Scale spread;

        Volley(Params p) {
            arrows = p.scale("arrows", null);
            spread = p.scale("spread", 6D);
        }

        @Override
        void shoot(Live l, Act a, EntityShootBowEvent e) {
            if (!(e.getProjectile() instanceof AbstractArrow) || e.getBow() == null || e.getBow().getType() != Material.BOW) {
                return; // a crossbow has its own way to shoot three
            }
            Vector v = e.getProjectile().getVelocity();
            int n = Math.min(12, (int) l.v(arrows));
            boolean critical = ((AbstractArrow) e.getProjectile()).isCritical();
            for (int i = 0; i < n; i++) {
                int side = (i / 2 + 1) * (i % 2 == 0 ? 1 : -1);
                Arrow x = a.player.launchProjectile(Arrow.class, v.clone().rotateAroundY(Math.toRadians(l.v(spread) * side)));
                x.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
                x.setCritical(critical);
            }
        }
    }

    /** The arrow turns to a creature ahead of it. Never to players. */
    static final class Seek extends Effect {
        private final Scale chance;
        private final Scale range;
        private final Scale strength;

        Seek(Params p) {
            chance = p.scale("chance", 100D);
            range = p.scale("range", 10D);
            strength = p.scale("strength", 0.25);
        }

        @Override
        void shoot(Live l, Act a, EntityShootBowEvent e) {
            if (e.getProjectile() instanceof AbstractArrow && ThreadLocalRandom.current().nextDouble() * 100 < l.v(chance)) {
                turn(l, a.player, (AbstractArrow) e.getProjectile(), 40);
            }
        }

        private void turn(Live l, Player p, AbstractArrow arrow, int left) {
            l.module.plugin().sched().entityLater(arrow, () -> {
                if (left <= 0 || !arrow.isValid() || arrow.isInBlock() || arrow.getVelocity().lengthSquared() < 0.05) {
                    return;
                }
                Vector fly = arrow.getVelocity();
                double r = Math.min(24, l.v(range));
                LivingEntity best = null;
                double most = 0.75; // only what lies ahead
                for (Entity t : arrow.getNearbyEntities(r, r, r)) {
                    if (t instanceof Player || !enemy(l.module, p, t) || !((LivingEntity) t).hasLineOfSight(arrow)) {
                        continue;
                    }
                    double cos = to(arrow, (LivingEntity) t).normalize().dot(fly.clone().normalize());
                    if (cos > most) {
                        most = cos;
                        best = (LivingEntity) t;
                    }
                }
                if (best != null) {
                    double speed = fly.length();
                    double k = Math.min(1, l.v(strength));
                    arrow.setVelocity(fly.normalize().multiply(1 - k).add(to(arrow, best).normalize().multiply(k)).normalize().multiply(speed));
                }
                turn(l, p, arrow, left - 1);
            }, 1);
        }

        private static Vector to(AbstractArrow arrow, LivingEntity t) {
            return t.getLocation().add(0, t.getHeight() * 0.6, 0).toVector().subtract(arrow.getLocation().toVector()).add(new Vector(0, 1e-6, 0));
        }
    }
}
