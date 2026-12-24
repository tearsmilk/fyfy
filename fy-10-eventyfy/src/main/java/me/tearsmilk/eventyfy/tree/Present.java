package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.eruption.Arc;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * One present. It is beaten open. What is inside is rolled when it bursts, the block on the ground is only its look: it is an own cell of
 * the mountain, so the land journal takes it away whatever happens to the server. Region thread of the place.
 */
final class Present {

    enum State { FLYING, CLOSED, GONE }

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** Ticks somebody still sees the line of a present he has hit. */
    private static final int WATCH = 40;
    /** Ticks the bow of the big one is in the air. */
    private static final int HOP = 9;

    private final Party home;
    final PresentSpec.Tier tier;
    final boolean big;
    /** The block it stands in; of the big one the middle of the lowest layer. */
    final Location cell;
    private final List<Block> blocks = new ArrayList<>();
    private final List<BlockData> looks = new ArrayList<>();
    private final Arc arc;
    private final int born;
    private State state = State.FLYING;
    private int since;
    private FallingBlock picture;
    private final List<Entity> labels = new ArrayList<>();
    private List<String> shown = new ArrayList<>();

    Health health;
    private int quarter = 4;
    /** The bow while it jumps, and the tick it is back. */
    private FallingBlock hopping;
    private int hopEnd;

    /** @param arc its way through the air, null when it appears on its place */
    Present(Party home, PresentSpec.Tier tier, boolean big, Location cell, Arc arc, int now) {
        this.home = home;
        this.tier = tier;
        this.big = big;
        this.cell = cell;
        this.born = now;
        this.health = new Health(tier.hits, home.spec.heal);
        this.arc = arc;
        if (arc != null) {
            Location from = new Location(cell.getWorld(), arc.x, arc.y, arc.z);
            picture = home.displays().block(from, data(tier.fly, Material.RED_WOOL), new Vector(arc.vx, arc.vy, arc.vz));
        }
    }

    private static BlockData data(String names, Material otherwise) {
        Material m = Compat.material(names);
        return (m == null || !m.isBlock() || m.isAir() ? otherwise : m).createBlockData();
    }

    State state() {
        return state;
    }

    Location middle() {
        return cell.clone().add(0.5, big ? 1.5 : 0.5, 0.5);
    }

    private Location top() {
        return cell.clone().add(0.5, big ? 4.2 : 1.1, 0.5);
    }

    void tick(int now, List<Player> near) {
        switch (state) {
            case FLYING:
                if (arc != null && now - born < arc.ticks) {
                    int t = now - born;
                    if ((now & 1) == 0) {
                        home.dust("dust", new Location(cell.getWorld(), arc.x(t), arc.y(t) + 0.5, arc.z(t)), 2, 0.15, 0, tier.color);
                    }
                } else {
                    land(now, near);
                }
                break;
            case CLOSED:
                closed(now, near);
                break;
            default:
        }
    }

    // ---------------------------------------------------------------- on the ground

    /** Nobody is closed in: while somebody stands there it waits, and pushes him aside. */
    private void land(int now, List<Player> near) {
        int late = now - born - (arc == null ? 0 : arc.ticks);
        BoundingBox room = big ? BoundingBox.of(cell.clone().add(-1, 0, -1), cell.clone().add(2, 4, 2)) : BoundingBox.of(cell.getBlock());
        boolean somebody = false;
        for (Player p : near) {
            if (p.getBoundingBox().overlaps(room)) {
                somebody = true;
                if (late > 60) {
                    Compat.teleport(p, home.beside(this, p.getLocation()));
                } else if (now % 5 == 0) {
                    Vector out = p.getLocation().toVector().subtract(middle().toVector()).setY(0);
                    out = out.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : out.normalize();
                    p.setVelocity(out.multiply(big ? 0.55 : 0.35).setY(0.2));
                }
            }
        }
        if (somebody) {
            if (now % 5 == 0) {
                home.dust("dust", middle(), 6, big ? 1.2 : 0.4, 0, tier.color);
            }
            return;
        }
        if (picture != null) {
            picture.remove();
        }
        if (big) {
            health = new Health(tier.hits + home.spec.hitsPerPlayer * Math.max(0, home.visitors() - 1), home.spec.heal);
            BlockData paper = data(tier.block, Material.RED_WOOL);
            BlockData ribbon = data(tier.fly, Material.YELLOW_WOOL);
            for (int dy = 0; dy < 3; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        put(cell.getBlock().getRelative(dx, dy, dz), dx == 0 || dz == 0 ? ribbon : paper);
                    }
                }
            }
            put(cell.getBlock().getRelative(0, 3, 0), data(home.spec.bow, Material.LANTERN));
        } else {
            BlockData look = data(tier.block, Material.CHEST);
            if (look instanceof Directional && !look.getMaterial().name().endsWith("SHULKER_BOX")) {
                ((Directional) look).setFacing(SIDES[home.any(4)]);
            }
            put(cell.getBlock(), look);
        }
        state = blocks.isEmpty() ? State.GONE : State.CLOSED;
        since = now;
        if (state == State.GONE) {
            return; // something else stands there
        }
        home.down(this);
        home.dust("dust", middle(), big ? 60 : 12, big ? 1.4 : 0.4, 0, tier.color);
        home.dust("item_snowball", middle(), big ? 40 : 10, big ? 1.2 : 0.4, 0.05, tier.color);
        Compat.sound(middle(), big ? "block.bell.use" : "block.wool.place", big ? 3f : 1f, big ? 0.8f : 0.7f);
        Compat.sound(middle(), "block.note_block.chime", big ? 2f : 0.8f, big ? 0.7f : 1.4f);
    }

    /** Somebody with the right to build has broken it: it stands there again. */
    private void mend() {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).isEmpty() && (hopping == null || i != blocks.size() - 1)) {
                blocks.get(i).setBlockData(looks.get(i), false);
            }
        }
    }

    /** Only cells of the mountain are touched: those come back by themselves. */
    private void put(Block b, BlockData look) {
        if (home.cell(b)) {
            b.setBlockData(look, false);
            blocks.add(b);
            looks.add(look);
            home.stands(b, this);
        }
    }

    private void closed(int now, List<Player> near) {
        if (!big && now - since > home.spec.life && !fought(near, now)) {
            home.dust("cloud", middle(), 6, 0.3, 0.02, tier.color);
            erase();
            state = State.GONE;
            return;
        }
        if (hopping != null && now >= hopEnd) {
            hopDown();
        }
        if (health.heal(now)) {
            quarter = 4;
            near.forEach(p -> blocks.forEach(b -> Compat.crack(p, b.getLocation(), 0)));
            Compat.sound(middle(), "block.note_block.chime", 0.7f, 0.6f);
        }
        if (now % 5 == 0) {
            draw();
        }
        if (now % 20 == 0) {
            mend();
        }
        if (tier.special && now % 10 == 0) {
            home.dust("end_rod", top(), 2, big ? 1 : 0.3, 0.02, tier.color);
        }
    }

    // ---------------------------------------------------------------- hits

    /** It does not vanish under the hands of those who are at it. */
    private boolean fought(List<Player> near, int now) {
        for (Player p : near) {
            if (health.fights(p.getUniqueId(), now, 60)) {
                return true;
            }
        }
        return false;
    }

    /** A hit that counts. */
    void hit(Player p, Location block, int now, List<Player> near) {
        if (state != State.CLOSED || health.left() == 1 && !home.allowed(p, this)) {
            return; // another plugin may keep it closed
        }
        boolean last = health.hit(p.getUniqueId(), p.getName(), now);
        float done = (float) health.damage();
        Location at = block.clone().add(0.5, 0.5, 0.5);
        home.chips(looks.get(Math.max(0, blocks.indexOf(block.getBlock()))), at, big ? 24 : 14, 0.35);
        if (last) {
            burst(p, near);
            return;
        }
        Compat.sound(at, "entity.player.attack.strong", 0.8f, 0.7f + 0.8f * done);
        Compat.sound(at, big ? "block.note_block.basedrum" : "block.wood.hit", 1f, 0.6f + 1.2f * done);
        home.dust("item_snowball", at, big ? 12 : 5, 0.4, 0.05, tier.color);
        String bar = home.bar(this);
        for (Player n : near) {
            Compat.crack(n, block, done);
            if (health.fights(n.getUniqueId(), now, WATCH)) {
                Compat.actionBar(n, bar);
            }
        }
        if (big) {
            shake(now);
            if (health.quarter() < quarter) {
                quarter = health.quarter();
                home.dust("firework", top(), 60, 0.6, 0.25, tier.color);
                home.dust("dust", top(), 40, 1.2, 0, tier.color);
                Compat.sound(middle(), "entity.firework_rocket.blast", 3f, 0.7f + 0.2f * (4 - quarter));
                Compat.sound(middle(), "entity.firework_rocket.twinkle", 2f, 1f);
            }
        }
        draw();
    }

    /** The bow jumps, snow falls off. */
    private void shake(int now) {
        home.dust("item_snowball", top().subtract(0, 1, 0), 25, 1.1, 0.1, tier.color);
        if (hopping != null || blocks.size() < 28) {
            return;
        }
        Block bow = blocks.get(blocks.size() - 1);
        bow.setBlockData(Material.AIR.createBlockData(), false);
        hopping = home.displays().block(bow.getLocation().add(0.5, 0, 0.5), looks.get(looks.size() - 1), new Vector(0, 0.2, 0));
        hopEnd = now + HOP;
    }

    private void hopDown() {
        hopping.remove();
        hopping = null;
        Block bow = blocks.get(blocks.size() - 1);
        if (bow.isEmpty()) {
            bow.setBlockData(looks.get(looks.size() - 1), false);
        }
    }

    private void burst(Player p, List<Player> near) {
        state = State.GONE;
        Location top = top();
        for (int i = 0; i < blocks.size(); i++) {
            Location b = blocks.get(i).getLocation();
            near.forEach(n -> Compat.crack(n, b, 0));
            home.chips(looks.get(i), b.clone().add(0.5, 0.5, 0.5), big ? 12 : 40, 0.4);
        }
        erase();
        Compat.sound(middle(), "block.wood.break", 1.2f, 0.8f);
        Compat.sound(middle(), "entity.firework_rocket." + (big ? "large_blast" : "blast"), big ? 4f : 1f, big ? 0.8f : 1.3f);
        Compat.sound(middle(), "entity.player.levelup", big ? 2f : 0.7f, big ? 0.8f : 1.5f);
        if (big) {
            Compat.sound(middle(), "entity.generic.explode", 3f, 1.1f);
        }
        home.dust("firework", middle(), big ? 120 : 20, big ? 1 : 0.3, big ? 0.3 : 0.12, tier.color);
        home.dust("dust", middle(), big ? 80 : 20, big ? 1.4 : 0.4, 0, tier.color);
        home.opened(p, this, top);
    }

    // ---------------------------------------------------------------- its look

    private void draw() {
        List<String> want = home.label(this);
        boolean whole = labels.size() == want.size() && labels.stream().allMatch(Entity::isValid);
        if (whole && want.equals(shown)) {
            return;
        }
        if (!whole) {
            unlabel();
            Location at = top().add(0, 0.15 + 0.27 * (want.size() - 1), 0);
            for (String line : want) {
                labels.add(home.displays().label(at, line));
                at.subtract(0, 0.27, 0);
            }
        } else {
            for (int i = 0; i < want.size(); i++) {
                labels.get(i).setCustomName(want.get(i));
            }
        }
        shown = want;
    }

    private void unlabel() {
        labels.forEach(Entity::remove);
        labels.clear();
        shown = new ArrayList<>();
    }

    private void erase() {
        unlabel();
        if (picture != null) {
            picture.remove();
        }
        if (hopping != null) {
            hopping.remove();
            hopping = null;
        }
        for (Block b : blocks) {
            BlockState s = b.getState();
            if (s instanceof Container) {
                ((Container) s).getInventory().clear(); // it is always empty; if not, nothing falls out
            }
            b.setBlockData(Material.AIR.createBlockData(), false);
            home.gone(b);
        }
        blocks.clear();
    }

    /** @param world false while Folia stops */
    void end(boolean world) {
        if (state != State.GONE) {
            state = State.GONE;
            if (world) {
                erase();
            }
        }
    }
}
