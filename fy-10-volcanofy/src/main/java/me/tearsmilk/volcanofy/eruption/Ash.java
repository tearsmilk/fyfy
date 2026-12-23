package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.util.Compat;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;

/** A thick cloud that drifts around the mountain. Inside it is hard to see and to walk; one can step out of its way. */
final class Ash {

    private final Eruption home;
    private final double turn;
    private double angle;
    private double way;
    private double drift = 0.03;
    private Location at;
    private final List<PotionEffect> effects = new ArrayList<>();

    Ash(Eruption home, double angle) {
        this.home = home;
        this.angle = angle;
        this.turn = home.random.nextBoolean() ? 1 : -1;
        this.way = home.place.radius + 1;
        for (String line : home.spec.ashEffects) {
            String[] words = line.trim().split("[\\s:]+");
            PotionEffectType type = Compat.effect(words[0]);
            if (type != null) {
                int level = words.length > 1 && words[1].matches("\\d{1,2}") ? Math.max(1, Integer.parseInt(words[1])) : 1;
                effects.add(new PotionEffect(type, 50, level - 1, false, false));
            }
        }
        move();
    }

    private void move() {
        angle += turn * 0.09 / Math.max(6, way);
        way += drift;
        if (way > home.place.reach - home.spec.ashRadius || way < home.place.radius) {
            drift = way < home.place.radius ? 0.03 : -0.03;
        }
        int x = home.place.x + (int) Math.round(Math.cos(angle) * way);
        int z = home.place.z + (int) Math.round(Math.sin(angle) * way);
        at = new Location(home.place.world, x + 0.5, home.surface(x, z) + 2, z + 0.5);
    }

    boolean covers(Location l) {
        return Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ()) <= home.spec.ashRadius && Math.abs(l.getY() - at.getY()) < 6;
    }

    void tick(int now, List<Player> near) {
        move();
        if (now % 2 == 0) {
            double r = home.spec.ashRadius;
            for (int i = 0; i < 4; i++) {
                double a = home.random.nextDouble() * Math.PI * 2;
                double d = Math.sqrt(home.random.nextDouble()) * r;
                Location l = at.clone().add(Math.cos(a) * d, home.random.nextDouble() * 4 - 1.5, Math.sin(a) * d);
                home.dust(i == 0 ? "campfire_cosy_smoke" : "large_smoke", l, i == 0 ? 1 : 3, 0.7, 0.005);
            }
        }
        if (now % 10 == 0) {
            for (Player p : near) {
                if (covers(p.getLocation()) && home.canTake(p)) {
                    effects.forEach(p::addPotionEffect);
                }
            }
        }
    }
}
