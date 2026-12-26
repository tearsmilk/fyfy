package me.tearsmilk.skillsfy.engine;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which blocks were laid by players: a bit for each block, 512 bytes for a cube of 16, in the data of the chunk itself. So it is
 * saved, copied and restored together with the blocks. All methods on the thread that owns the block.
 */
public final class Placed {

    private static final long FRESH = 1_000_000_000L;

    private static final class At {
        final UUID world;
        final int x;
        final int y;
        final int z;

        At(Block b) {
            world = b.getWorld().getUID();
            x = b.getX();
            y = b.getY();
            z = b.getZ();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof At && ((At) o).x == x && ((At) o).y == y && ((At) o).z == z && ((At) o).world.equals(world);
        }

        @Override
        public int hashCode() {
            return (x * 31 + y) * 31 + z;
        }
    }

    private final Plugin plugin;
    /** Blocks broken a moment ago: those who look at the drops still have to know. */
    private final ConcurrentHashMap<At, Long> broken = new ConcurrentHashMap<>();
    private final java.util.Set<At> going = ConcurrentHashMap.newKeySet();

    Placed(Plugin plugin) {
        this.plugin = plugin;
    }

    private NamespacedKey key(int y) {
        int section = y >> 4;
        return new NamespacedKey(plugin, section < 0 ? "placed_m" + -section : "placed_" + section);
    }

    private static int bit(Block b) {
        return (b.getY() & 15) << 8 | (b.getZ() & 15) << 4 | b.getX() & 15;
    }

    /** Laid by a player, or it was until a moment ago. */
    public boolean is(Block b) {
        if (!broken.isEmpty()) {
            Long when = broken.get(new At(b));
            if (when != null && System.nanoTime() - when < FRESH) {
                return true;
            }
        }
        return marked(b);
    }

    boolean marked(Block b) {
        byte[] bits = b.getChunk().getPersistentDataContainer().get(key(b.getY()), PersistentDataType.BYTE_ARRAY);
        int bit = bit(b);
        return bits != null && bits.length == 512 && (bits[bit >> 3] & 1 << (bit & 7)) != 0;
    }

    void set(Block b, boolean placed) {
        Chunk chunk = b.getChunk();
        PersistentDataContainer data = chunk.getPersistentDataContainer();
        NamespacedKey key = key(b.getY());
        byte[] bits = data.get(key, PersistentDataType.BYTE_ARRAY);
        if (bits == null || bits.length != 512) {
            if (!placed) {
                return;
            }
            bits = new byte[512];
        }
        int bit = bit(b);
        byte was = bits[bit >> 3];
        byte now = (byte) (placed ? was | 1 << (bit & 7) : was & ~(1 << (bit & 7)));
        if (now == was) {
            return;
        }
        bits[bit >> 3] = now;
        if (!placed && empty(bits)) {
            data.remove(key);
        } else {
            data.set(key, PersistentDataType.BYTE_ARRAY, bits);
        }
    }

    private static boolean empty(byte[] bits) {
        for (byte b : bits) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    /** The block is being broken: the mark goes when that has really happened ({@link #gone}), and until then and a moment longer it counts. */
    void broken(Block b) {
        if (!marked(b)) {
            return;
        }
        long now = System.nanoTime();
        At at = new At(b);
        broken.put(at, now);
        going.add(at);
        if (broken.size() > 512) {
            broken.values().removeIf(t -> now - t > FRESH);
        }
    }

    /** It has been broken a tick ago; nothing happens when a new one has been laid there meanwhile. */
    void gone(Block b) {
        if (going.remove(new At(b))) {
            set(b, false);
        }
    }

    void laid(Block b) {
        going.remove(new At(b));
        set(b, true);
    }

    /** Here stands a new one that nobody has laid. */
    void natural(Location at) {
        set(at.getBlock(), false);
    }
}
