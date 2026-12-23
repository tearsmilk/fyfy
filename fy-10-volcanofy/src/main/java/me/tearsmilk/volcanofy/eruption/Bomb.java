package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.util.Compat;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** A lump of lava. A ring on the ground shows where it comes down, and it hurts only who is still inside. */
final class Bomb {

    private final Eruption home;
    private final Location target;
    private final Arc arc;
    private final BlockData look;
    private final int start;
    private final int launch;
    private final int hit;
    private FallingBlock picture;
    private boolean over;

    Bomb(Eruption home, Arc arc, Location target, BlockData look, int now) {
        this.home = home;
        this.arc = arc;
        this.target = target;
        this.look = look;
        this.start = now;
        this.launch = now + 1 + Math.max(0, home.spec.bombWarning - arc.ticks);
        this.hit = launch + arc.ticks;
    }

    boolean over() {
        return over;
    }

    void tick(int now, List<Player> near) {
        if (over) {
            return;
        }
        if (now == launch) {
            Location from = new Location(target.getWorld(), arc.x, arc.y, arc.z);
            picture = home.displays().block(from, look, new Vector(arc.vx, arc.vy, arc.vz));
            picture.setFireTicks(arc.ticks + 20);
            Compat.sound(from, "entity.blaze.shoot", 2f, 0.5f);
        }
        if (now >= hit) {
            impact(near);
            return;
        }
        if (now > launch && (now & 1) == 0) {
            int t = now - launch;
            home.dust("large_smoke", new Location(target.getWorld(), arc.x(t), arc.y(t), arc.z(t)), 2, 0.1, 0.01);
        }
        if ((now - start) % 4 == 0) { // the ring, and a second one that closes in
            double r = home.spec.bombRadius;
            ring(r, 20);
            ring(r * (hit - now) / Math.max(1, hit - start), 10);
        }
        if ((now - start) % 10 == 0) {
            Compat.sound(target, "block.note_block.hat", 1f, 0.6f + 1.2f * (now - start) / Math.max(1, hit - start));
        }
    }

    private void ring(double radius, int points) {
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            home.dye(target.clone().add(Math.cos(a) * radius, 0.15, Math.sin(a) * radius), Eruption.RED);
        }
    }

    /** Whether somebody standing there is hit. */
    static boolean reaches(Location target, Location l, double radius) {
        return target.getWorld().equals(l.getWorld()) && Math.hypot(l.getX() - target.getX(), l.getZ() - target.getZ()) <= radius
                && l.getY() > target.getY() - 1.5 && l.getY() < target.getY() + 3;
    }

    private void impact(List<Player> near) {
        over = true;
        erase();
        double wide = home.spec.bombRadius / 3;
        home.dust("explosion", target.clone().add(0, 0.5, 0), 3, wide, 0);
        home.dust("lava", target.clone().add(0, 0.3, 0), 14, wide, 0);
        home.dust("flame", target.clone().add(0, 0.3, 0), 20, wide, 0.05);
        Compat.sound(target, "entity.generic.explode", 1.6f, 0.8f);
        for (Player p : near) {
            Location l = p.getLocation();
            if (reaches(target, l, home.spec.bombRadius)) {
                double part = 1 - 0.5 * Math.hypot(l.getX() - target.getX(), l.getZ() - target.getZ()) / home.spec.bombRadius;
                if (home.hurt(p, home.spec.bombDamage * part, home.spec.bombBurn, false, "bomb") && home.spec.bombPush > 0) {
                    Vector push = l.toVector().subtract(target.toVector()).setY(0);
                    push = push.lengthSquared() < 0.01 ? new Vector(0, 0, 0) : push.normalize().multiply(home.spec.bombPush);
                    p.setVelocity(push.setY(0.35));
                }
            }
        }
    }

    private void erase() {
        if (picture != null) {
            picture.remove();
        }
    }

    void end(boolean entities) {
        over = true;
        if (entities) {
            erase();
        }
    }
}
