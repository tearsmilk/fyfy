package me.tearsmilk.eventyfy.terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Every block of one mountain on one piece of land, in the order of growth. Coordinates are relative
 * to the middle block on the ground. No Bukkit: runs on any thread.
 */
public final class Plan {

    /** Columns whose ground lies deeper than this get nothing: a ravine or the edge of an island. */
    private static final int DEEPEST = 24;

    public final int reach;
    /** Cells sorted by the moment they appear. */
    public final int count;
    public final short[] x;
    public final short[] y;
    public final short[] z;
    public final byte[] role;
    /** Moment of growth 0..1. */
    public final float[] when;
    /** Index into {@link #palette}. */
    public final char[] block;
    public final List<String> palette = new ArrayList<>();
    /** Top solid or lava block of every column, see {@link #column}; NO_GROUND where there is no land. */
    public final int[] surface;
    public final int[] ground;
    /** Level of the lava in the column or NO_GROUND. */
    public final int[] lava;
    public final List<int[]> vents = new ArrayList<>();
    /** Ways of the lava over the surface, from a rim down to the foot: {dx, dy, dz} of surface blocks. */
    public final List<List<int[]>> streams = new ArrayList<>();
    /** Free places on firm ground for presents: {dx, dy, dz} of the first free block. The first one is for the big present. */
    public final List<int[]> spots = new ArrayList<>();
    /** The first spot is the bottom middle of 3x3x4 free blocks; false when there was no room for that: then it is like the others. */
    public boolean roomy;
    /** Middle of every entrance of the dome, on the floor: {dx, dy, dz} of the first free block. */
    public final List<int[]> doors = new ArrayList<>();
    /** Top of the tree or null. */
    public int[] star;
    public final int minY;
    public final int maxY;

    private final Map<String, Integer> index = new LinkedHashMap<>();
    private final List<int[]> cells = new ArrayList<>();
    private final Land land;
    private final Form form;
    private final Noise noise;
    private final EnumMap<Role, Mix> look;

    /** What a mountain is made of and how it is decorated. */
    public static final class Style {
        public final EnumMap<Role, Mix> look = new EnumMap<>(Role.class);
        public int veins = 5;
        public int spikes;
        public int spikeHeight = 5;
        /** Part of the height where the HIGH blocks begin. */
        public double high = 0.66;
        public double low = 0.3;
    }

    public Plan(Form form, Style style, Land land, long seed) {
        this.form = form;
        this.land = land;
        this.look = style.look;
        this.noise = new Noise(seed * 31 + 7);
        this.reach = form.reach;
        int side = form.side();
        surface = new int[side * side];
        ground = new int[side * side];
        lava = new int[side * side];
        relief();
        boolean[] trail = trails();
        for (int[] v : form.vents) {
            vents.add(new int[]{v[0], Math.max(surface[column(v[0], v[1])], 0), v[1]});
        }
        int[] tall = spikes(style, trail);
        veins(style.veins, tall);
        boolean[] glow = new boolean[side * side];
        for (List<int[]> s : streams) {
            for (int[] c : s) {
                glow[column(c[0], c[2])] = true;
            }
        }
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                fill(dx, dz, style, glow, tall);
            }
        }
        for (int i = 0; i < tall.length; i++) {
            surface[i] += tall[i];
        }
        cells.sort(Comparator.<int[]>comparingInt(c -> c[4]).thenComparingInt(c -> c[1]));
        count = cells.size();
        x = new short[count];
        y = new short[count];
        z = new short[count];
        role = new byte[count];
        when = new float[count];
        block = new char[count];
        int lowest = 0;
        int highest = 0;
        for (int i = 0; i < count; i++) {
            int[] c = cells.get(i);
            x[i] = (short) c[0];
            y[i] = (short) c[1];
            z[i] = (short) c[2];
            role[i] = (byte) c[3];
            when[i] = c[4] / 1e6f;
            block[i] = (char) c[5];
            lowest = Math.min(lowest, c[1]);
            highest = Math.max(highest, c[1]);
        }
        minY = lowest;
        maxY = highest;
        cells.clear();
    }

    /**
     * A structure that somebody else has thought out.
     *
     * @param done    {dx, dy, dz, role, moment * 1e6, index into the palette}
     * @param ground  natural ground by column, NO_GROUND where there is none
     * @param surface where one stands when it is ready
     */
    Plan(int reach, Land land, List<int[]> done, List<String> palette, int[] ground, int[] surface) {
        this.form = null;
        this.land = land;
        this.look = new EnumMap<>(Role.class);
        this.noise = new Noise(0);
        this.reach = reach;
        this.ground = ground;
        this.surface = surface;
        this.lava = new int[ground.length];
        Arrays.fill(lava, Land.NO_GROUND);
        this.palette.addAll(palette);
        this.cells.addAll(done);
        cells.sort(Comparator.<int[]>comparingInt(c -> c[4]).thenComparingInt(c -> c[1]));
        count = cells.size();
        x = new short[count];
        y = new short[count];
        z = new short[count];
        role = new byte[count];
        when = new float[count];
        block = new char[count];
        int lowest = 0;
        int highest = 0;
        for (int i = 0; i < count; i++) {
            int[] c = cells.get(i);
            x[i] = (short) c[0];
            y[i] = (short) c[1];
            z[i] = (short) c[2];
            role[i] = (byte) c[3];
            when[i] = c[4] / 1e6f;
            block[i] = (char) c[5];
            lowest = Math.min(lowest, c[1]);
            highest = Math.max(highest, c[1]);
        }
        minY = lowest;
        maxY = highest;
        cells.clear();
    }

    public int column(int dx, int dz) {
        return (dx + reach) * (2 * reach + 1) + dz + reach;
    }

    private boolean inside(int dx, int dz) {
        return Math.abs(dx) <= reach && Math.abs(dz) <= reach;
    }

    /** Lay the form over the real ground: level in the middle, following the land towards the edge. */
    private void relief() {
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int i = column(dx, dz);
                int g = land.ground(dx, dz);
                lava[i] = Land.NO_GROUND;
                if (g == Land.NO_GROUND || g < -DEEPEST) {
                    ground[i] = Land.NO_GROUND;
                    surface[i] = Land.NO_GROUND;
                    continue;
                }
                ground[i] = g;
                surface[i] = g;
                double t = Math.min(1, Math.hypot(dx, dz) / form.radius);
                double blend = t * t * t;
                if (form.lake[i] != Form.NONE) {
                    int level = (int) form.lake[i];
                    int floor = Math.max(g, (int) Math.round(form.rise[i]));
                    surface[i] = Math.max(floor, level);
                    if (floor < level) {
                        lava[i] = level;
                    }
                } else if (form.rise[i] > 0.35) {
                    surface[i] = Math.max(g, (int) Math.round(form.rise[i] + g * blend));
                }
            }
        }
        int side = form.side();
        for (int dx = 1 - reach; dx < reach; dx++) { // the land may have pulled a wall below the lava
            for (int dz = 1 - reach; dz < reach; dz++) {
                int i = column(dx, dz);
                if (lava[i] == Land.NO_GROUND) {
                    continue;
                }
                for (int n : new int[]{i - 1, i + 1, i - side, i + side}) {
                    if (surface[n] != Land.NO_GROUND && lava[n] == Land.NO_GROUND && surface[n] < lava[i]) {
                        surface[n] = lava[i];
                    }
                }
            }
        }
    }

    /** From every crater, once its lava has cooled to a crust, two ways lead to the foot: steps up are one block high. */
    private boolean[] trails() {
        int side = form.side();
        boolean[] trail = new boolean[surface.length];
        boolean[] seen = new boolean[surface.length];
        for (int start = 0; start < lava.length; start++) {
            if (lava[start] == Land.NO_GROUND || seen[start]) {
                continue;
            }
            List<Integer> lake = new ArrayList<>();
            lake.add(start);
            seen[start] = true;
            for (int k = 0; k < lake.size(); k++) {
                for (int n : new int[]{lake.get(k) - 1, lake.get(k) + 1, lake.get(k) - side, lake.get(k) + side}) {
                    if (n >= 0 && n < lava.length && lava[n] != Land.NO_GROUND && !seen[n]) {
                        seen[n] = true;
                        lake.add(n);
                    }
                }
            }
            List<Integer> first = trail(lake, trail, null);
            if (first != null) {
                trail(lake, trail, first);
            }
        }
        return trail;
    }

    /**
     * The way that needs the least digging. A place of an earlier way keeps its height.
     *
     * @param first another way from this lake: this one goes to the other side and does not touch it
     */
    private List<Integer> trail(List<Integer> lake, boolean[] trail, List<Integer> first) {
        int side = form.side();
        double[] cost = new double[surface.length];
        Arrays.fill(cost, Double.MAX_VALUE);
        int[] high = new int[surface.length];
        int[] from = new int[surface.length];
        boolean[] done = new boolean[surface.length];
        PriorityQueue<double[]> queue = new PriorityQueue<>(Comparator.<double[]>comparingDouble(a -> a[0]).thenComparingDouble(a -> a[1]));
        for (int i : lake) {
            cost[i] = 0;
            high[i] = surface[i];
            from[i] = -1;
            queue.add(new double[]{0, i});
        }
        int awayX = 0;
        int awayZ = 0;
        if (first != null) {
            awayX = first.get(0) / side - reach;
            awayZ = first.get(0) % side - reach;
            for (int i : first) {
                done[i] = lava[i] == Land.NO_GROUND;
            }
        }
        int end = -1;
        while (!queue.isEmpty()) {
            int i = (int) queue.poll()[1];
            if (done[i]) {
                continue;
            }
            done[i] = true;
            int dx = i / side - reach;
            int dz = i % side - reach;
            if (Math.hypot(dx, dz) > form.radius + 1 && high[i] == ground[i] && dx * awayX + dz * awayZ <= 0) {
                end = i;
                break;
            }
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (!inside(dx + d[0], dz + d[1])) {
                    continue;
                }
                int n = column(dx + d[0], dz + d[1]);
                if (done[n] || surface[n] == Land.NO_GROUND) {
                    continue;
                }
                int y = lava[n] != Land.NO_GROUND || trail[n] ? surface[n] : Math.min(surface[n], Math.max(high[i] + 1, lowest(n)));
                if (y > high[i] + 1 || kept(dx + d[0], y + 1, dz + d[1]) || kept(dx + d[0], y + 2, dz + d[1])) {
                    continue;
                }
                double c = cost[i] + 0.2 + (surface[n] - y) + Math.max(0, high[i] - y - 3);
                if (c < cost[n]) {
                    cost[n] = c;
                    high[n] = y;
                    from[n] = i;
                    queue.add(new double[]{c, n});
                }
            }
        }
        if (end < 0) {
            return null; // walls of natural rock or chests all around
        }
        List<Integer> way = new ArrayList<>();
        for (int i = end; i >= 0; i = from[i]) {
            way.add(i);
            trail[i] = true;
        }
        for (int i : way) {
            if (surface[i] <= high[i]) {
                continue;
            }
            surface[i] = high[i];
            for (int n : new int[]{i - 1, i + 1, i - side, i + side}) { // not a crack: its sides are cut too
                if (n >= 0 && n < surface.length && !trail[n] && lava[n] == Land.NO_GROUND && surface[n] != Land.NO_GROUND) {
                    surface[n] = Math.min(surface[n], Math.max(high[i] + 1, lowest(n)));
                }
            }
        }
        return way;
    }

    /** How deep a column may be cut: not into the land and not below the lava next to it. */
    private int lowest(int i) {
        int side = form.side();
        int y = ground[i];
        for (int n : new int[]{i - 1, i + 1, i - side, i + side}) {
            if (n >= 0 && n < lava.length && lava[n] != Land.NO_GROUND) {
                y = Math.max(y, lava[n]);
            }
        }
        return y;
    }

    /** Lava finds its way down from the rims: always to the lowest place next to it, a little random. */
    private void veins(int wanted, int[] tall) {
        if (wanted <= 0 || vents.isEmpty()) {
            return;
        }
        int made = 0;
        for (int n = 0; n < wanted * 3 && made < wanted; n++) {
            int[] vent = vents.get(n % vents.size());
            double angle = (n * 2.399963 + noise.white(n, 1, 1) * 0.9 + noise.white(0, 0, 3) * 6.28) % (Math.PI * 2);
            int[] start = null; // the highest place behind the last lava in this direction
            for (double d = 0; d < 2 * reach; d += 0.5) {
                int qx = (int) Math.round(vent[0] + Math.cos(angle) * d);
                int qz = (int) Math.round(vent[2] + Math.sin(angle) * d);
                if (!inside(qx, qz) || surface[column(qx, qz)] == Land.NO_GROUND) {
                    break;
                }
                if (lava[column(qx, qz)] != Land.NO_GROUND) {
                    start = null;
                } else if (start == null || surface[column(qx, qz)] > surface[column(start[0], start[1])]) {
                    start = new int[]{qx, qz};
                }
            }
            if (start == null) {
                continue;
            }
            int px = start[0];
            int pz = start[1];
            List<int[]> way = new ArrayList<>();
            boolean[] been = new boolean[surface.length];
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            while (inside(px, pz) && surface[column(px, pz)] != Land.NO_GROUND && way.size() < 4 * reach) {
                int here = surface[column(px, pz)];
                been[column(px, pz)] = true;
                way.add(new int[]{px, here, pz});
                if (form.far[column(px, pz)] > 1.12) {
                    break;
                }
                double best = Double.MAX_VALUE;
                int[] next = null;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int qx = px + d[0];
                    int qz = pz + d[1];
                    if (!inside(qx, qz) || been[column(qx, qz)] || surface[column(qx, qz)] == Land.NO_GROUND
                            || lava[column(qx, qz)] != Land.NO_GROUND || tall[column(qx, qz)] > 0) {
                        continue;
                    }
                    double cost = Math.max(-3, surface[column(qx, qz)] - here) - (d[0] * dirX + d[1] * dirZ) * 1.3
                            + noise.white(qx, n, qz) * 0.9;
                    if (cost < best) {
                        best = cost;
                        next = new int[]{qx, qz, d[0], d[1]};
                    }
                }
                if (next == null) {
                    break;
                }
                px = next[0];
                pz = next[1];
                double out = Math.max(1, Math.hypot(px - vent[0], pz - vent[2]));
                dirX = dirX * 0.8 + next[2] * 0.1 + (px - vent[0]) / out * 0.1;
                dirZ = dirZ * 0.8 + next[3] * 0.1 + (pz - vent[2]) / out * 0.1;
            }
            if (way.size() >= 5 && way.size() < 3 * form.radius && form.far[column(px, pz)] > 0.9) {
                streams.add(way);
                made++;
            }
        }
    }

    /** Height added to a column by needles and boulders. */
    private int[] spikes(Style style, boolean[] trail) {
        int[] tall = new int[surface.length];
        Mix mix = look.get(Role.SPIKE);
        if (mix == null || mix.isEmpty()) {
            return tall;
        }
        int made = 0;
        for (int n = 0; n < style.spikes * 6 && made < style.spikes; n++) {
            double angle = noise.white(n, 11, 0) * Math.PI * 2;
            double r = (0.3 + 0.68 * Math.sqrt(noise.white(n, 12, 0))) * form.radius;
            double cx = Math.cos(angle) * r;
            double cz = Math.sin(angle) * r;
            double size = 0.55 + 0.45 * noise.white(n, 13, 0);
            double high = Math.max(1, style.spikeHeight * size);
            double wide = Math.max(1.3, Math.min(2.4, high / 3));
            int box = (int) Math.ceil(wide);
            boolean free = true;
            for (int i = -box; i <= box && free; i++) {
                for (int j = -box; j <= box && free; j++) {
                    int px = (int) Math.round(cx) + i;
                    int pz = (int) Math.round(cz) + j;
                    free = inside(px, pz) && lava[column(px, pz)] == Land.NO_GROUND && surface[column(px, pz)] != Land.NO_GROUND
                            && tall[column(px, pz)] == 0 && !trail[column(px, pz)];
                }
            }
            for (int[] v : vents) {
                free &= Math.hypot(cx - v[0], cz - v[2]) > 3 + wide;
            }
            if (!free) {
                continue;
            }
            made++;
            for (int i = -box; i <= box; i++) {
                for (int j = -box; j <= box; j++) {
                    int px = (int) Math.round(cx) + i;
                    int pz = (int) Math.round(cz) + j;
                    double d = Math.hypot(px - cx, pz - cz) / wide;
                    if (d < 1) {
                        tall[column(px, pz)] = (int) Math.max(1, Math.round(high * (1 - d) + noise.white(px, 14, pz) * 0.8));
                    }
                }
            }
        }
        return tall;
    }

    private boolean kept(int dx, int dy, int dz) {
        return inside(dx, dz) && land.at(dx, dy, dz) == Land.Kind.KEEP;
    }

    /** Something here or next to here must not lose its support. */
    private boolean keepNear(int dx, int dy, int dz) {
        return kept(dx, dy, dz) || kept(dx, dy + 1, dz) || kept(dx, dy - 1, dz) || kept(dx + 1, dy, dz) || kept(dx - 1, dy, dz)
                || kept(dx, dy, dz + 1) || kept(dx, dy, dz - 1);
    }

    private void fill(int dx, int dz, Style style, boolean[] glow, int[] tall) {
        int i = column(dx, dz);
        int g = ground[i];
        if (g == Land.NO_GROUND) {
            return;
        }
        int s = surface[i];
        boolean mountain = s > g || lava[i] != Land.NO_GROUND;
        double edge = Math.max(0, form.far[i] - 1) * form.radius / Math.max(1, form.foot); // 0 at the mountain, 1 where the foot ends
        double burnTime = 0.02 + 0.3 * Math.min(1, Math.hypot(dx, dz) / reach);
        if (!mountain) {
            double burnt = 1 - edge + 0.22 * noise.fractal(dx / 3.5 - 9, dz / 3.5);
            boolean scorch = edge < 1 && burnt > 0.1 + 0.55 * noise.white(dx, 21, dz) || glow[i];
            if (!scorch && (edge >= 1 || burnt < 0.4) && tall[i] == 0) {
                return;
            }
            if (scorch && land.at(dx, g, dz) == Land.Kind.SOLID && !keepNear(dx, g, dz)) {
                add(dx, g, dz, glow[i] ? Role.VEIN : Role.FOOT, burnTime + 0.03, roll(dx, g, dz));
            }
        } else {
            if (s == g && land.at(dx, g, dz) == Land.Kind.SOLID && !keepNear(dx, g, dz)) {
                add(dx, g, dz, band(dx, g, dz, i, style, glow[i]), moment(dx, s, dz, s + tall[i]), roll(dx, g, dz));
            }
            int shown = s; // blocks above this can be seen from a side
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (inside(dx + d[0], dz + d[1])) {
                    int n = column(dx + d[0], dz + d[1]);
                    shown = Math.min(shown, lava[n] != Land.NO_GROUND ? floor(n) : surface[n]);
                }
            }
            int bed = lava[i] == Land.NO_GROUND ? s : floor(i);
            for (int y = g + 1; y <= s; y++) {
                if (kept(dx, y, dz) || land.at(dx, y, dz) == Land.Kind.SOLID) { // a roof, a wall, an overhang
                    continue;
                }
                Role role = y > bed ? Role.LAKE : lava[i] != Land.NO_GROUND ? Role.VEIN
                        : y == s || y > shown ? band(dx, y, dz, i, style, glow[i] && y == s) : Role.CORE;
                add(dx, y, dz, role, moment(dx, y, dz, s + tall[i]), roll(dx, y, dz));
            }
        }
        int roof = s;
        for (int k = 1; k <= tall[i] && !kept(dx, roof + 1, dz) && land.at(dx, roof + 1, dz) != Land.Kind.SOLID; k++) {
            roof++;
            add(dx, roof, dz, Role.SPIKE, moment(dx, roof, dz, s + tall[i]), roll(dx, roof, dz));
        }
        int top = Math.min(land.top(dx, dz), roof + 60);
        for (int y = roof + 1; y <= top; y++) {
            if (land.at(dx, y, dz) == Land.Kind.PLANT && !keepNear(dx, y, dz)) {
                add(dx, y, dz, Role.CLEAR, burnTime * (0.7 + 0.3 * noise.white(dx, y, dz)), 0);
            }
        }
    }

    /** Ground under the lava of a column. */
    private int floor(int column) {
        return Math.max(ground[column], (int) Math.round(form.rise[column]));
    }

    /** The mountain comes out of the ground as a whole, the peak first: its shape is right at every moment. */
    private double moment(int dx, int y, int dz, int s) {
        double lag = noise.white(dx, 41, dz) * 0.9; // columns do not jump all at once
        return 0.1 + 0.88 * Math.max(0, Math.min(1, 1 - (s - y + lag) / Math.max(1, form.height + 1)));
    }

    private Role band(int dx, int y, int dz, int column, Style style, boolean glow) {
        if (glow) {
            return Role.VEIN;
        }
        for (int ox = -2; ox <= 2; ox++) {
            for (int oz = -2; oz <= 2; oz++) {
                if (inside(dx + ox, dz + oz) && ox * ox + oz * oz < 7) {
                    int l = lava[column(dx + ox, dz + oz)];
                    if (l != Land.NO_GROUND && y >= l - 1) {
                        return Role.RIM;
                    }
                }
            }
        }
        if (form.shapeHasPools() && y == surface[column] && y > ground[column] && pool(dx, y, dz)) {
            return Role.POOL;
        }
        double f = y / form.height + 0.13 * noise.fractal(dx / 5.0 + y / 9.0, dz / 5.0);
        return f < style.low ? Role.LOW : f < style.high ? Role.MID : Role.HIGH;
    }

    /** A place on a step that is closed from all sides keeps water. */
    private boolean pool(int dx, int y, int dz) {
        if (noise.smooth(dx / 3.0, y, dz / 3.0) < 0.5) {
            return false;
        }
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                if (!inside(dx + ox, dz + oz) || surface[column(dx + ox, dz + oz)] < y) {
                    return false;
                }
            }
        }
        return true;
    }

    private double roll(int dx, int y, int dz) {
        double patch = noise.smooth(dx / 2.7, y / 2.2, dz / 2.7);
        // the middle of smooth noise is crowded: spread it, then blur the borders of the patches
        double even = patch < 0.5 ? 2 * patch * patch : 1 - 2 * (1 - patch) * (1 - patch);
        return Math.min(0.999999, 0.6 * even + 0.4 * noise.white(dx, y, dz));
    }

    private void add(int dx, int y, int dz, Role role, double when, double roll) {
        String name = "AIR";
        if (role != Role.CLEAR) {
            Mix mix = look.get(role);
            if (mix == null || mix.isEmpty()) {
                mix = look.get(role == Role.POOL || role == Role.RIM || role == Role.HIGH || role == Role.LOW ? Role.MID : Role.CORE);
            }
            name = mix.pick(roll);
        }
        Integer b = index.get(name);
        if (b == null) {
            b = palette.size();
            index.put(name, b);
            palette.add(name);
        }
        cells.add(new int[]{dx, y, dz, role.ordinal(), (int) (when * 1e6), b});
    }

    /** Cells of one role, for a look that changes during the event. */
    public int[] of(Role wanted) {
        int[] found = new int[count];
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (role[i] == wanted.ordinal()) {
                found[n++] = i;
            }
        }
        return Arrays.copyOf(found, n);
    }

    public List<String> blocks() {
        return Collections.unmodifiableList(palette);
    }
}
