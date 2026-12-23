package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.eruption.Arc;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One present. What is inside is rolled when it is opened, the block on the ground is only its look: it is an own cell of
 * the mountain, so the land journal takes it away whatever happens to the server. Region thread of the place.
 */
final class Present {

    enum State { FLYING, CLOSED, OPEN, GONE }

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** Ticks an open present is still seen. */
    private static final int SHOWN = 30;
    private static final int LAMPS = 20;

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

    private UUID opener;
    private String openerName = "";
    private int done;
    /** Blocks the opener may be away. */
    private double leash;
    private int told = -1000;
    private boolean loud;

    /** @param from where it flies from, null when it appears on its place */
    Present(Party home, PresentSpec.Tier tier, boolean big, Location cell, Location from, int now) {
        this.home = home;
        this.tier = tier;
        this.big = big;
        this.cell = cell;
        this.born = now;
        if (from == null) {
            arc = null;
            return;
        }
        arc = Arc.between(from.getX(), from.getY(), from.getZ(), cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, 1.2);
        picture = home.displays().block(from, data(tier.fly, Material.RED_WOOL), new Vector(arc.vx, arc.vy, arc.vz));
    }

    private static BlockData data(String names, Material otherwise) {
        Material m = Compat.material(names);
        return (m == null || !m.isBlock() || m.isAir() ? otherwise : m).createBlockData();
    }

    State state() {
        return state;
    }

    UUID opener() {
        return opener;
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
            case OPEN:
                if (now - since > SHOWN) {
                    home.dust("cloud", middle(), 8, big ? 1 : 0.3, 0.02, tier.color);
                    erase();
                    state = State.GONE;
                }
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
            if (blocks.get(i).isEmpty()) {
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
        if (!big && opener == null && now - since > home.spec.life) {
            home.dust("cloud", middle(), 6, 0.3, 0.02, tier.color);
            erase();
            state = State.GONE;
            return;
        }
        if (opener != null) {
            opening(now, near);
        }
        if (state == State.CLOSED && now % 5 == 0) {
            draw();
        }
        if (state == State.CLOSED && now % 20 == 0) {
            mend();
        }
        if (state == State.CLOSED && tier.special && now % 10 == 0) {
            home.dust("end_rod", top(), 2, big ? 1 : 0.3, 0.02, tier.color);
        }
    }

    // ---------------------------------------------------------------- opening

    /** Somebody has clicked it. */
    void click(Player p, int now) {
        if (state != State.CLOSED) {
            home.tell(p, "present.gone");
            return;
        }
        if (opener != null) {
            if (!opener.equals(p.getUniqueId())) {
                home.tell(p, "present.taken", "player", openerName);
            }
            return;
        }
        if (!home.mayOpen(p)) {
            return;
        }
        opener = p.getUniqueId();
        openerName = p.getName();
        done = 0;
        leash = Math.max(home.spec.radius + (big ? 1.5 : 0), way(p.getLocation()) + 0.3); // from afar he need not come closer
        Compat.sound(middle(), "block.wool.hit", 1f, 0.8f);
        loud = big && now - told > 100; // somebody who clicks on and on does not fill the chat
        if (loud) {
            told = now;
            home.announce("big.opening", "player", openerName, "seconds", seconds());
        }
    }

    private String seconds() {
        return String.valueOf((tier.open - done + 19) / 20);
    }

    private double way(Location l) {
        return Math.hypot(l.getX() - cell.getX() - 0.5, l.getZ() - cell.getZ() - 0.5);
    }

    private boolean close(Player p) {
        Location l = p.getLocation();
        return l.getWorld().equals(cell.getWorld()) && way(l) <= leash && Math.abs(l.getY() - cell.getY()) <= 5;
    }

    private void opening(int now, List<Player> near) {
        Player p = null;
        for (Player n : near) {
            p = n.getUniqueId().equals(opener) ? n : p;
        }
        if (p == null || !home.canTake(p) || !close(p)) {
            interrupt(p, "present.far");
            return;
        }
        done++;
        if (now % 4 == 0) {
            int lit = Math.min(LAMPS, done * LAMPS / tier.open);
            StringBuilder bar = new StringBuilder("&a");
            for (int i = 0; i < LAMPS; i++) {
                bar.append(i == lit ? "&7" : "").append('|');
            }
            Compat.actionBar(p, home.text("present.opening", "tier", home.name(tier), "bar", bar.toString(), "seconds", seconds()));
        }
        if (done % 10 == 0) {
            home.dust("dust", top(), 3, 0.3, 0, tier.color);
            Compat.sound(middle(), "block.wool.step", 0.8f, 0.8f + 0.8f * done / tier.open);
        }
        if (done >= tier.open) {
            if (!home.allowed(p, this)) {
                interrupt(null, "");
                return;
            }
            open(p, now);
        }
    }

    /** @param p the opener, null when he is not here any more */
    void interrupt(Player p, String why) {
        String who = openerName;
        opener = null;
        openerName = "";
        done = 0;
        if (p != null) {
            home.tell(p, why);
        }
        if (loud) {
            home.announce("big.interrupted", "player", who);
        }
        Compat.sound(middle(), "block.chest.close", 1f, 0.7f);
    }

    private void open(Player p, int now) {
        state = State.OPEN;
        since = now;
        unlabel();
        BlockState b = blocks.get(0).getState();
        if (b instanceof Lidded) {
            ((Lidded) b).open();
        }
        Compat.sound(middle(), "block.chest.open", 1.2f, 1.2f);
        Compat.sound(middle(), "entity.player.levelup", big ? 2f : 0.7f, big ? 0.8f : 1.5f);
        home.dust("firework", top(), big ? 80 : 20, big ? 1 : 0.3, 0.12, tier.color);
        home.dust("dust", top(), big ? 80 : 20, big ? 1.2 : 0.4, 0, tier.color);
        home.opened(p, this, top());
    }

    // ---------------------------------------------------------------- its look

    private void draw() {
        List<String> want = home.label(this, openerName, done * 100 / tier.open);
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
