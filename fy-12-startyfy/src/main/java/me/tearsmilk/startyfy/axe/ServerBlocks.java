package me.tearsmilk.startyfy.axe;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Real blocks behind {@link State}. All methods but those with a Block work on any thread. */
public final class ServerBlocks implements Blocks {

    /** Blocks that were renamed: new name, old name. */
    private static final String[][] RENAMED = {{"short_grass", "grass"}, {"dirt_path", "grass_path"}, {"iron_chain", "chain"},
            {"water_cauldron", "cauldron"}};

    private static final class Known {
        final BlockData data;
        final Material material;

        Known(BlockData data) {
            this.data = data;
            this.material = data.getMaterial();
        }
    }

    private final Map<BlockData, State> states = new ConcurrentHashMap<>();
    private final Map<Material, Boolean> tiles = new ConcurrentHashMap<>();
    private final Map<String, Tag<Material>> tags = new ConcurrentHashMap<>();
    private static Method minHeight;

    static {
        try {
            minHeight = World.class.getMethod("getMinHeight");
        } catch (NoSuchMethodException e) {
            minHeight = null; // before 1.17 the world starts at 0
        }
    }

    public static int minY(World w) {
        try {
            return minHeight == null ? 0 : (Integer) minHeight.invoke(w);
        } catch (IllegalAccessException | InvocationTargetException e) {
            return 0;
        }
    }

    public State of(BlockData data) {
        State s = states.get(data);
        if (s == null) {
            s = State.of(data.getAsString());
            if (s.server == null) {
                s.server = new Known(data.clone());
            }
            states.put(data.clone(), s);
        }
        return s;
    }

    /** The server's object for a state, or null when it does not know it. Do not change it. */
    public BlockData data(State s) {
        Known k = known(s);
        return k == null ? null : k.data;
    }

    private Known known(State s) {
        Object k = s.server;
        if (k == null) {
            try {
                k = new Known(Bukkit.createBlockData(s.text));
                s.server = k;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return (Known) k;
    }

    @Override
    public State find(String word) {
        String text = word.toLowerCase(Locale.ROOT).trim();
        State found = exact(text);
        for (int i = 0; found == null && i < RENAMED.length; i++) {
            for (int from = 0; from < 2 && found == null; from++) {
                String old = RENAMED[i][from];
                String bare = text.startsWith("minecraft:") ? text.substring(10) : text;
                if (bare.equals(old) || bare.startsWith(old + "[")) {
                    found = exact(RENAMED[i][1 - from] + bare.substring(old.length()));
                }
            }
        }
        return found;
    }

    private State exact(String text) {
        if (text.isEmpty() || !Character.isLetterOrDigit(text.charAt(0))) {
            return null;
        }
        try {
            return of(Bukkit.createBlockData(text));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Material material(State s) {
        Known k = known(s);
        return k == null ? Material.AIR : k.material;
    }

    @Override
    public boolean solid(State s) {
        return material(s).isSolid();
    }

    public boolean occluding(State s) {
        return material(s).isOccluding();
    }

    @Override
    public boolean liquid(State s) {
        return s.type.equals("minecraft:water") || s.type.equals("minecraft:lava") || s.type.equals("minecraft:bubble_column");
    }

    private Tag<Material> tag(String name) {
        return tags.computeIfAbsent(name.toLowerCase(Locale.ROOT), n -> {
            String[] key = n.contains(":") ? n.split(":", 2) : new String[] {"minecraft", n};
            try {
                return Bukkit.getTag(Tag.REGISTRY_BLOCKS, new NamespacedKey(key[0], key[1]), Material.class);
            } catch (IllegalArgumentException e) {
                return null;
            }
        });
    }

    @Override
    public Boolean tagged(State s, String tag) {
        Tag<Material> t = tag(tag);
        return t == null ? null : t.isTagged(material(s));
    }

    @Override
    public boolean isTag(String tag) {
        return tag(tag) != null;
    }

    public Collection<State> group(String tag) {
        Tag<Material> t = tag(tag);
        List<State> out = new ArrayList<>();
        if (t != null) {
            for (Material m : t.getValues()) {
                out.add(of(m.createBlockData()));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- on the thread of the block

    public State at(Block b) {
        return of(b.getBlockData());
    }

    /** Whether the block has contents of its own: a chest, a sign, a head ... */
    public boolean isTile(Block b, State now) {
        if (now.isAir()) {
            return false;
        }
        Boolean known = tiles.get(material(now));
        if (known == null) {
            known = b.getState() instanceof TileState;
            tiles.put(material(now), known);
        }
        return known;
    }

    /** Without neighbours noticing it. */
    public boolean put(Block b, State s) {
        BlockData data = data(s);
        if (data == null) {
            return false;
        }
        b.setBlockData(data, false);
        return true;
    }
}
