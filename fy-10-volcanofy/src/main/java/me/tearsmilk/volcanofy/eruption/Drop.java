package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.loot.LootTable;
import me.tearsmilk.volcanofy.util.Compat;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * One piece of loot from the crater to the pocket. The piece itself is this object: it is handed over in one place,
 * {@link #take}, and what lies in the world is only its picture. So it cannot be sucked up, merged, burnt, stolen by a
 * mob or doubled, and it does not matter whether the picture is lost: the next look draws it again.
 */
final class Drop {

    enum State { FLYING, HOT, READY, TAKEN, GONE }

    private final Eruption home;
    final LootTable.Entry entry;
    /** One piece of the item, null for money and commands. */
    final ItemStack item;
    private final ItemStack look;
    final String name;
    private final Arc arc;
    private final int thrown;
    private Location at;

    private State state = State.FLYING;
    /** Pieces, or money. */
    private double left;
    private boolean touched;
    private int coolAt;
    private int goneAt;
    private Item picture;
    private String shown = "";

    Drop(Eruption home, LootTable.Prize prize, ItemStack item, ItemStack look, String name, Arc arc, Location landing, int tick) {
        this.home = home;
        this.entry = prize.entry;
        this.left = prize.amount;
        this.item = item;
        this.look = look;
        this.name = name;
        this.arc = arc;
        this.at = landing;
        this.thrown = tick;
        picture = home.displays().item(new Location(landing.getWorld(), arc.x, arc.y, arc.z), look, new Vector(arc.vx, arc.vy, arc.vz));
        picture.setFireTicks(arc.ticks + 40);
        picture.setGlowing(home.rules.glow);
    }

    State state() {
        return state;
    }

    double left() {
        return left;
    }

    Location at() {
        return at;
    }

    boolean over() {
        return state == State.TAKEN || state == State.GONE;
    }

    void tick(int now, List<Player> near) {
        switch (state) {
            case FLYING:
                if (now - thrown >= arc.ticks) {
                    land(now);
                } else if ((now & 1) == 0) {
                    int t = now - thrown;
                    home.dust(home.trail, new Location(at.getWorld(), arc.x(t), arc.y(t), arc.z(t)), 2, 0.08, 0.01);
                }
                break;
            case HOT:
                if (now >= coolAt) {
                    cool();
                } else {
                    if ((now - coolAt) % 20 == 0) {
                        show(now);
                    }
                    if (now % 10 == 0) {
                        picture.setFireTicks(30);
                        Player p = closest(near);
                        if (p != null) {
                            Compat.actionBar(p, home.text("loot.still-hot", "item", name, "seconds", String.valueOf(seconds(now))));
                        }
                    }
                }
                keep(now);
                break;
            case READY:
                if (now >= goneAt) {
                    state = State.GONE;
                    home.dust("smoke", at.clone().add(0, 0.3, 0), 6, 0.15, 0.01);
                    erase();
                    break;
                }
                keep(now);
                if ((now & 1) == 0) {
                    Player p = closest(near);
                    if (p != null) {
                        take(p, now);
                    }
                }
                if (entry.rare && now % 5 == 0) {
                    home.dust("end_rod", at.clone().add(0, 1.2, 0), 2, 0.25, 0.01);
                }
                break;
            default:
        }
    }

    private int seconds(int now) {
        return Math.max(1, (coolAt - now + 19) / 20);
    }

    private void land(int now) {
        erase();
        state = home.rules.hotTicks > 0 ? State.HOT : State.READY;
        coolAt = now + home.rules.hotTicks;
        goneAt = coolAt + home.rules.lifeTicks;
        draw(now);
        home.dust("lava", at, 4, 0.2, 0);
        home.dust("large_smoke", at, 4, 0.2, 0.02);
        Compat.sound(at, "block.fire.extinguish", 0.5f, 1.4f);
    }

    private void cool() {
        state = State.READY;
        picture.setFireTicks(0);
        picture.setGlowing(entry.rare && home.rules.glow);
        show(0);
        home.dust("cloud", at.clone().add(0, 0.2, 0), 3, 0.1, 0.01);
    }

    /** The picture has to lie where the loot is. */
    private void keep(int now) {
        if (now % 10 != 0) {
            return;
        }
        World w = at.getWorld();
        Location real = picture.isValid() ? picture.getLocation() : null;
        boolean away = real == null || Math.abs(real.getX() - at.getX()) > 0.7 || Math.abs(real.getZ() - at.getZ()) > 0.7
                || real.getY() - at.getY() > 1.3;
        if (!away && at.getY() - real.getY() > 0.3 && picture.isOnGround()) {
            at = new Location(w, at.getX(), real.getY(), at.getZ()); // the ground under it went down
        }
        if (at.getBlock().getType().isOccluding()) { // the ground came up
            Integer y = Ground.y(w, at.getBlockX(), at.getBlockY() + 1, at.getBlockZ());
            if (y != null && y + 1 > at.getY()) {
                at = Ground.top(w, at.getBlockX(), y, at.getBlockZ());
                away = true;
            }
        }
        if (away) {
            erase();
            draw(now);
        }
    }

    private void draw(int now) {
        shown = "";
        picture = home.displays().item(at, look, new Vector(0, 0, 0));
        picture.setGlowing(home.rules.glow && (state == State.HOT || entry.rare));
        if (state == State.HOT) {
            picture.setFireTicks(30);
        }
        show(now);
    }

    private void show(int now) {
        if (!home.rules.names) {
            return;
        }
        String amount = entry.money != null ? "" : entry.item == null ? "" : String.valueOf((int) left);
        String text = home.text(state == State.HOT ? "loot.hot" : amount.isEmpty() ? "loot.ready-one" : "loot.ready",
                "item", name, "amount", amount, "seconds", state == State.HOT ? String.valueOf(seconds(now)) : "0");
        if (!text.equals(shown)) {
            shown = text;
            picture.setCustomName(text);
            picture.setCustomNameVisible(!text.isEmpty());
        }
    }

    private void erase() {
        if (picture != null) {
            picture.remove();
        }
    }

    private Player closest(List<Player> near) {
        Player best = null;
        double bestWay = Double.MAX_VALUE;
        for (Player p : near) {
            Location l = p.getLocation();
            double dy = l.getY() - at.getY();
            double way = Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ());
            if (way <= home.rules.pickupRadius && dy > -1.9 && dy < 1.2 && way < bestWay && p.getWorld().equals(at.getWorld()) && home.canTake(p)) {
                best = p;
                bestWay = way;
            }
        }
        return best;
    }

    /** The only way out of here. */
    private void take(Player p, int now) {
        if (!home.allowed(p, this)) {
            return;
        }
        double taken = left;
        if (item != null) {
            taken = Eruption.put(p, item, (int) left);
            if (taken == 0) {
                if (now % 20 == 0) {
                    Compat.actionBar(p, home.text("loot.full"));
                }
                return;
            }
        }
        left -= taken;
        boolean first = !touched;
        touched = true;
        if (left <= 0) {
            state = State.TAKEN;
            erase();
        } else {
            show(now);
        }
        home.taken(p, this, taken, first);
    }

    /** Take it away without giving it to anybody. @param entities false while Folia stops */
    void end(boolean entities) {
        if (!over()) {
            state = State.GONE;
        }
        if (entities) {
            erase();
        }
    }
}
