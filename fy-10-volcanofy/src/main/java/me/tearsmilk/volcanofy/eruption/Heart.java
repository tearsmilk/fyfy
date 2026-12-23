package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.util.Compat;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.UUID;

/**
 * The heart of the volcano. It is never an item in an inventory: it either lies somewhere or belongs to its carrier, and
 * only one of both. Won by carrying it out of the zone of the mountain, or by staying next to it ("hold").
 */
final class Heart {

    enum State { LYING, CARRIED, WON, LOST }

    /** Seconds before the end at which the carrier is warned. */
    private static final int WARN = 15;

    private final Eruption home;
    private final ItemStack look;
    private final Location crater;

    private State state = State.LYING;
    private Location at;
    private int coolAt;
    private Item picture;
    private String shown = "";
    /** In CARRIED the carrier, in WON the winner. */
    private UUID owner;
    private String ownerName = "";
    /** The carrier has been told that the time runs out. */
    private boolean warned;
    /** Ticks somebody has held the place, for "hold". */
    private int held;
    private UUID holder;

    Heart(Eruption home, ItemStack look, Location crater, int now) {
        this.home = home;
        this.look = look;
        this.crater = crater;
        this.at = crater;
        this.coolAt = now + home.rules.heartHotTicks;
    }

    synchronized State state() {
        return state;
    }

    synchronized UUID owner() {
        return owner;
    }

    synchronized Location at() {
        return at.clone();
    }

    synchronized void tick(int now, List<Player> near) {
        if (state == State.LYING) {
            lying(now, near);
        } else if (state == State.CARRIED) {
            carried(now, near);
        }
    }

    private void lying(int now, List<Player> near) {
        if (now % 10 == 0) {
            draw(now);
            Location up = at.clone();
            for (int i = 0; i < 12; i++) {
                home.dust(home.trail, up.add(0, 1, 0), 1, 0.05, 0);
            }
            home.dust("lava", at, 1, 0.2, 0);
        }
        if (now < coolAt || (now & 1) != 0) {
            return;
        }
        if (home.rules.hold) {
            hold(now, near);
            return;
        }
        Player best = null;
        double bestWay = home.rules.pickupRadius + 0.3;
        for (Player p : near) {
            double way = flat(p.getLocation(), at);
            if (way <= bestWay && Math.abs(p.getLocation().getY() - at.getY()) < 2 && home.canTake(p) && p.getGameMode() != GameMode.CREATIVE && !p.isFlying()) {
                best = p;
                bestWay = way;
            }
        }
        if (best != null) {
            erase();
            state = State.CARRIED;
            owner = best.getUniqueId();
            ownerName = best.getName();
            at = best.getLocation();
            warned = false;
            home.announce("heart.taken", "player", ownerName);
            Compat.sound(at, "block.beacon.activate", 2f, 0.7f);
            burden(best);
        }
    }

    private void hold(int now, List<Player> near) {
        Player only = null;
        boolean fight = false;
        for (Player p : near) {
            if (flat(p.getLocation(), at) <= home.rules.holdRadius && Math.abs(p.getLocation().getY() - at.getY()) < 4
                    && home.canTake(p) && p.getGameMode() != GameMode.CREATIVE && !p.isFlying()) {
                fight |= only != null;
                only = p;
            }
        }
        if (fight) {
            return; // several want it: the time stands still
        }
        if (only == null || !only.getUniqueId().equals(holder)) {
            held = Math.max(0, held - 4); // it cools down twice as fast as it was held
            if (only != null && held == 0) {
                holder = only.getUniqueId();
            }
            return;
        }
        held += 2;
        if (now % 20 == 0) {
            Compat.actionBar(only, home.text("heart.holding", "seconds", String.valueOf((home.rules.holdTicks - held + 19) / 20)));
        }
        if (held >= home.rules.holdTicks) {
            won(only);
        }
    }

    private void carried(int now, List<Player> near) {
        Player p = null;
        for (Player n : near) {
            p = n.getUniqueId().equals(owner) ? n : p;
        }
        if (p == null || p.isDead() || !home.canTake(p) || p.isFlying()) {
            drop(p == null ? at : p.getLocation(), now, "heart.dropped");
            return;
        }
        if (flat(p.getLocation(), at) > 6) { // thrown somewhere without a teleport event: nobody runs that fast
            drop(at, now, "heart.dropped");
            return;
        }
        at = p.getLocation();
        if (p.isGliding()) {
            p.setGliding(false);
        }
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        double left = home.rules.carryTo - home.place.flatDistance(at);
        if (left <= 0) {
            won(p);
            return;
        }
        if (now % 2 == 0) {
            home.dust(home.trail, at.clone().add(0, 2.2, 0), 2, 0.15, 0.01);
        }
        if (now % 20 == 0) {
            burden(p);
        }
        int seconds = home.secondsLeft();
        String blocks = String.valueOf((int) Math.ceil(left));
        if (seconds <= WARN && !warned) {
            warned = true;
            home.tell(p, "heart.warning", "seconds", String.valueOf(seconds), "blocks", blocks);
            Compat.sound(at, "block.note_block.pling", 1.5f, 1.6f);
        }
        if (now % 10 == 0) {
            Compat.actionBar(p, home.text(seconds <= WARN ? "heart.hurry" : "heart.carrying", "blocks", blocks, "seconds", String.valueOf(seconds)));
        }
    }

    /** Short effects renewed every second, so that nothing stays on the player whatever happens. */
    private void burden(Player p) {
        PotionEffectType glow = Compat.effect("glowing");
        PotionEffectType slow = Compat.effect("slowness");
        if (home.rules.heartGlow && glow != null) {
            p.addPotionEffect(new PotionEffect(glow, 45, 0, false, false));
        }
        if (home.rules.heartSlow > 0 && slow != null) {
            p.addPotionEffect(new PotionEffect(slow, 45, home.rules.heartSlow - 1, false, false));
        }
    }

    /** The carrier died, left, teleported: the heart stays where he was. */
    synchronized boolean lose(UUID player, Location where) {
        if (state != State.CARRIED || !player.equals(owner)) {
            return false;
        }
        drop(where, home.now(), "heart.dropped");
        return true;
    }

    private void drop(Location where, int now, String message) {
        String who = ownerName;
        state = State.LYING;
        owner = null;
        ownerName = "";
        World w = crater.getWorld();
        at = crater;
        if (w.equals(where.getWorld()) && home.place.flatDistance(where) < home.place.reach) {
            Integer y = Ground.y(w, where.getBlockX(), home.surface(where.getBlockX(), where.getBlockZ()), where.getBlockZ());
            if (y != null) {
                at = Ground.top(w, where.getBlockX(), y, where.getBlockZ());
            }
        }
        coolAt = now + home.rules.heartAgainTicks;
        home.announce(message, "player", who, "x", String.valueOf(at.getBlockX()), "y", String.valueOf(at.getBlockY()), "z", String.valueOf(at.getBlockZ()));
        Compat.sound(at, "block.beacon.deactivate", 2f, 0.7f);
    }

    private void won(Player p) {
        state = State.WON;
        erase();
        owner = p.getUniqueId();
        ownerName = p.getName();
        home.heartWon(p.getUniqueId(), p.getName());
        home.dust("totem_of_undying", p.getLocation().add(0, 1, 0), 60, 0.6, 0.4);
        Compat.sound(p.getLocation(), "ui.toast.challenge_complete", 2f, 1f);
    }

    private void draw(int now) {
        if (picture == null || !picture.isValid() || flat(picture.getLocation(), at) > 0.7 || Math.abs(picture.getLocation().getY() - at.getY()) > 2) {
            erase();
            shown = "";
            picture = home.displays().item(at.clone().add(0, 0.2, 0), look, new Vector(0, 0, 0));
            picture.setGlowing(true);
        }
        int wait = (coolAt - now + 19) / 20;
        String text = wait > 0 ? home.text("heart.hot", "seconds", String.valueOf(wait)) : home.text(home.rules.hold ? "heart.hold" : "heart.ready", "seconds", String.valueOf(home.secondsLeft()));
        if (!text.equals(shown)) {
            shown = text;
            picture.setCustomName(text);
            picture.setCustomNameVisible(!text.isEmpty());
        }
    }

    private void erase() {
        if (picture != null) {
            picture.remove();
            picture = null;
        }
    }

    /**
     * The volcano is over. A heart that is still on the mountain goes cold, also in the hands of its carrier.
     *
     * @param entities false while Folia stops
     */
    synchronized void end(boolean aborted, boolean entities) {
        if (entities) {
            erase();
        }
        if (state == State.LYING || state == State.CARRIED) {
            state = State.LOST;
            if (!aborted) {
                home.announce("heart.lost");
            }
        }
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
