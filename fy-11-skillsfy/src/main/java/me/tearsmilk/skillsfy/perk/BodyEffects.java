package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** What happens to the player himself. */
final class BodyEffects {

    /** Everything unpleasant, by the current names. */
    static final List<String> BAD = Arrays.asList("slowness", "mining_fatigue", "nausea", "blindness", "hunger", "weakness", "poison", "wither", "levitation",
            "unluck", "bad_omen", "darkness", "instant_damage", "infested", "oozing", "weaving", "wind_charged");

    private BodyEffects() {
    }

    static boolean bad(PotionEffectType type) {
        return BAD.stream().anyMatch(n -> type.equals(Compat.effect(n)));
    }

    static final class Heal extends Effect {
        private final String on;
        private final Scale amount;
        private final Scale percent;
        private final Scale chance;

        Heal(Params p) {
            on = p.word("after", null, "block", "hit", "kill", "use");
            amount = p.scale("amount", 0D);
            percent = p.scale("percent", 0D);
            chance = p.scale("chance", 100D);
        }

        private void heal(Live l, Act a, double damage) {
            double v = (l.v(amount) + damage * l.v(percent) / 100) * a.factor;
            Player p = a.player;
            if (v > 0 && !p.isDead() && a.roll(l.v(chance) / a.factor)) {
                p.setHealth(Math.max(p.getHealth(), Math.min(Compat.attribute(p, "MAX_HEALTH"), p.getHealth() + v)));
            }
        }

        @Override
        void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {
            if (on.equals("block") && b.natural) {
                heal(l, a, 0);
            }
        }

        @Override
        void hit(Live l, Act a, double damage) {
            if (on.equals("hit") && a.factor > 0) {
                heal(l, a, damage);
            }
        }

        @Override
        void kill(Live l, Act a, EntityDeathEvent e, boolean farmed) {
            if (on.equals("kill") && a.factor > 0) {
                heal(l, a, 0);
            }
        }

        @Override
        void use(Live l, Act a) {
            if (on.equals("use")) {
                heal(l, a, 0);
            }
        }
    }

    static final class Potion extends Effect {
        private final PotionEffectType type;
        private final Scale level;

        Potion(Params p) {
            type = FightEffects.effect(p);
            level = p.scale("level", 1D);
        }

        @Override
        void tick(Live l, Act a, State s) {
            if (!l.on(a.player, a)) {
                return;
            }
            // the picture blinks during the last ten seconds of night vision
            boolean night = type.equals(PotionEffectType.NIGHT_VISION);
            int amplifier = Math.max(0, (int) l.v(level) - 1);
            PotionEffect now = a.player.getPotionEffect(type);
            if (now == null || now.getAmplifier() < amplifier || now.getAmplifier() == amplifier && now.getDuration() < (night ? 240 : 40)) {
                a.player.addPotionEffect(new PotionEffect(type, night ? 300 : 70, amplifier, true, false, true));
            }
        }

        @Override
        void use(Live l, Act a) {
            tick(l, a, null);
        }
    }

    /** Applied by {@link Attributes}. */
    static final class Attribute extends Effect {
        final String name;
        private final Scale amount;
        final boolean percent;
        private final boolean hundredth;

        Attribute(Params p) {
            name = p.text("attribute", null).toUpperCase(Locale.ROOT);
            amount = p.scale("amount", null);
            percent = p.flag("percent");
            hundredth = p.flag("hundredth");
            if (Attributes.find(name) == null) {
                throw new IllegalArgumentException("attribute: there is no \"" + name + "\"");
            }
        }

        double amount(Live l) {
            return percent || hundredth ? l.v(amount) / 100 : l.v(amount);
        }
    }

    static final class Launch extends Effect {
        private final Scale forward;
        private final Scale up;

        Launch(Params p) {
            forward = p.scale("forward", 0D);
            up = p.scale("up", 0D);
        }

        @Override
        void use(Live l, Act a) {
            Vector v = a.player.getLocation().getDirection().setY(0);
            v = v.lengthSquared() < 0.001 ? new Vector() : v.normalize().multiply(l.v(forward));
            a.player.setVelocity(v.setY(l.v(up)));
            a.player.setFallDistance(0);
            Compat.sound(a.player.getLocation(), "entity.phantom.flap", 0.5f, 1.4f);
            a.player.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, a.player.getLocation(), 8, 0.2, 0.05, 0.2, 0.02);
        }
    }

    static final class Cleanse extends Effect {
        Cleanse(Params p) {
        }

        @Override
        void use(Live l, Act a) {
            for (PotionEffect e : a.player.getActivePotionEffects()) {
                if (bad(e.getType())) {
                    a.player.removePotionEffect(e.getType());
                }
            }
            Compat.sound(a.player.getLocation(), "entity.generic.drink", 0.7f, 1.2f);
        }
    }

    static final class Energy extends Effect {
        final Scale max;
        final Scale regen;

        Energy(Params p) {
            max = p.scale("max", 0D);
            regen = p.scale("regen", 0D);
        }
    }

    /** Waiting for active perks becomes shorter. */
    static final class Hurry extends Effect {
        private final String on;
        private final Scale seconds;

        Hurry(Params p) {
            on = p.word("after", "kill", "kill", "hit");
            seconds = p.scale("seconds", null);
        }

        @Override
        void hit(Live l, Act a, double damage) {
            if (on.equals("hit")) {
                l.module.state(a.player).pool.hurry((long) (l.v(seconds) * 1000));
            }
        }

        @Override
        void kill(Live l, Act a, EntityDeathEvent e, boolean farmed) {
            if (on.equals("kill")) {
                l.module.state(a.player).pool.hurry((long) (l.v(seconds) * 1000));
            }
        }
    }

    static final class Food extends Effect {
        final Scale food;
        final Scale saturation;

        Food(Params p) {
            food = p.scale("food", 0D);
            saturation = p.scale("saturation", 0D);
        }
    }

    static final class SkillXp extends Effect {
        final Match skill;
        final Scale percent;

        SkillXp(Params p) {
            Match m = p.match("skill");
            skill = m == null ? Match.ANY : m;
            percent = p.scale("percent", null);
        }
    }
}
