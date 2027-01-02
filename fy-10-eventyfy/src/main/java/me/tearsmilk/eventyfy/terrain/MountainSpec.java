package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Params;
import org.bukkit.Material;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The block "mountain:" of a kind: shape, size, blocks. Immutable. */
public final class MountainSpec implements TerrainSpec {

    private static final Map<Role, String[]> DEFAULTS = new EnumMap<>(Role.class);

    static {
        DEFAULTS.put(Role.CORE, new String[]{"BLACKSTONE 2", "BASALT"});
        DEFAULTS.put(Role.LOW, new String[]{"TUFF|ANDESITE 2", "COBBLESTONE", "BASALT"});
        DEFAULTS.put(Role.MID, new String[]{"BASALT 2", "BLACKSTONE 2", "TUFF|ANDESITE"});
        DEFAULTS.put(Role.HIGH, new String[]{"BLACKSTONE 3", "BASALT"});
        DEFAULTS.put(Role.RIM, new String[]{"BLACKSTONE 3", "MAGMA_BLOCK"});
        DEFAULTS.put(Role.VEIN, new String[]{"MAGMA_BLOCK"});
        DEFAULTS.put(Role.LAKE, new String[]{"LAVA"});
        DEFAULTS.put(Role.FOOT, new String[]{"COARSE_DIRT 2", "BASALT", "TUFF|ANDESITE"});
        DEFAULTS.put(Role.POOL, new String[]{"WATER"});
        DEFAULTS.put(Role.SPIKE, new String[]{"BASALT"});
    }

    final Shape shape;
    final int radius;
    final int height;
    final int foot;
    final double crater;
    final double rough;
    final Plan.Style style;
    /** Looks of the glowing blocks after the eruption. */
    final Mix veinCold;
    final Mix lakeCold;

    private MountainSpec(Shape shape, int radius, int height, int foot, double crater, double rough, Plan.Style style, Mix veinCold, Mix lakeCold) {
        this.shape = shape;
        this.radius = radius;
        this.height = height;
        this.foot = foot;
        this.crater = crater;
        this.rough = rough;
        this.style = style;
        this.veinCold = veinCold;
        this.lakeCold = lakeCold;
    }

    /** Never throws; mistakes go to p.problem(). The caller calls p.finish(). */
    public static MountainSpec read(Params p) {
        String[] names = Arrays.stream(Shape.values()).map(s -> s.name().toLowerCase(Locale.ROOT)).toArray(String[]::new);
        Shape shape = Shape.of(p.choice("shape", "cone", names));
        int radius = p.integer("radius", 18, 8, 32);
        int height = p.integer("height", 18, 5, 48);
        int foot = p.integer("foot", 5, 0, 12);
        double crater = p.number("crater", 0.24, 0.1, 0.5);
        double rough = p.number("roughness", 1, 0, 2);
        Plan.Style style = new Plan.Style();
        style.veins = p.integer("veins", 5, 0, 16);
        style.spikes = p.integer("spikes", 0, 0, 60);
        style.spikeHeight = p.integer("spike-height", 5, 1, 16);
        style.low = p.number("low-until", 0.3, 0, 1);
        style.high = p.number("high-from", 0.66, 0, 1);
        Params b = p.child("blocks");
        for (Map.Entry<Role, String[]> e : DEFAULTS.entrySet()) {
            String key = e.getKey().name().toLowerCase(Locale.ROOT);
            style.look.put(e.getKey(), mix(b, key, e.getValue(), e.getKey() == Role.LAKE || e.getKey() == Role.POOL));
        }
        Mix veinCold = mix(b, "vein-cold", new String[]{"BASALT 2", "BLACKSTONE"}, false);
        Mix lakeCold = mix(b, "lake-cold", new String[]{"OBSIDIAN 2", "MAGMA_BLOCK", "BLACKSTONE"}, false);
        b.finish();
        return new MountainSpec(shape, radius, height, foot, crater, rough, style, veinCold, lakeCold);
    }

    /** Whole blocks only. */
    static Mix mix(Params p, String key, Mix def) {
        return p.lines(key).isEmpty() ? def : mix(p, key, def.lines(), false);
    }

    private static Mix mix(Params p, String key, String[] def, boolean liquid) {
        List<String> lines = p.lines(key);
        if (lines.isEmpty()) {
            return Mix.of(Arrays.asList(def));
        }
        Set<String> good = new LinkedHashSet<>();
        for (String line : lines) {
            Mix one = Mix.of(Collections.singletonList(line));
            if (one.isEmpty()) {
                p.problem("'" + key + "': cannot read '" + line + "', write it like: BASALT 3");
                continue;
            }
            Material m = Compat.material(one.names().get(0));
            boolean fits = m != null && m.isBlock() && !blockEntity(m)
                    && (liquid && (m == Material.LAVA || m == Material.WATER) || m.isSolid() && !m.hasGravity() && m.isOccluding() || m == Material.PACKED_ICE || m == Material.MAGMA_BLOCK
                    || m.isSolid() && !m.hasGravity() && (m.name().endsWith("_ICE") || m.name().endsWith("GLASS") || m.name().endsWith("LEAVES") || m == Material.SOUL_SAND
                    || m.name().equals("MUD") || m == Material.GLOWSTONE || m == Material.SEA_LANTERN));
            if (fits) {
                good.add(line);
            } else {
                p.problem("'" + key + "': '" + one.names().get(0) + "' is not a whole block of this server that stays where it is put");
            }
        }
        return Mix.of(good.isEmpty() ? Arrays.asList(def) : good);
    }

    private static boolean blockEntity(Material m) {
        String n = m.name();
        return n.contains("CHEST") || n.contains("SPAWNER") || n.contains("FURNACE") || n.contains("COMMAND") || n.contains("STRUCTURE_BLOCK")
                || n.equals("JIGSAW") || n.contains("DISPENSER") || n.contains("DROPPER") || n.equals("JUKEBOX") || n.equals("BEEHIVE") || n.equals("BEE_NEST")
                || n.contains("SCULK_") || n.equals("BARREL") || n.equals("SMOKER") || n.contains("SHULKER") || n.contains("VAULT") || n.equals("TNT")
                || n.equals("CREAKING_HEART") || n.equals("CRAFTER") || n.equals("POTENT_SULFUR") || n.startsWith("SUSPICIOUS_") || n.equals("BEDROCK") || n.equals("BARRIER");
    }

    /** The same mountain, smaller. The search tries it when the full size fits nowhere. @param scale 0.5..1 */
    @Override
    public MountainSpec scaled(double scale) {
        if (scale >= 1) {
            return this;
        }
        double k = Math.max(0.4, scale);
        Plan.Style s = new Plan.Style();
        s.look.putAll(style.look);
        s.veins = style.veins;
        s.spikes = (int) Math.ceil(style.spikes * k);
        s.spikeHeight = (int) Math.max(1, Math.round(style.spikeHeight * k));
        s.low = style.low;
        s.high = style.high;
        return new MountainSpec(shape, (int) Math.max(8, Math.round(radius * k)), (int) Math.max(5, Math.round(height * k)),
                (int) Math.round(foot * k), crater, rough, s, veinCold, lakeCold);
    }

    /** Pure and heavy: off the server threads. */
    @Override
    public Plan plan(Land land, long seed) {
        return new Plan(new Form(shape, radius, height, foot, crater, rough, seed), style, land, seed);
    }

    /** Biggest horizontal distance of a changed block, the scorched foot included. */
    @Override
    public int reach() {
        return radius + foot;
    }

    @Override
    public Mix cold(Role role) {
        return role == Role.VEIN ? veinCold : role == Role.LAKE ? lakeCold : null;
    }

    /** Biggest height over the ground block, needles included. */
    @Override
    public int height() {
        return height + 2 + (style.spikes > 0 ? style.spikeHeight + 1 : 0);
    }
}
