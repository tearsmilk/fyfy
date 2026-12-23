package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Material;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Geometry of one meteorite: which blocks around the landing point belong to it. Made
 * again for every event, so two meteorites of the same shape still look different.
 */
public final class Form {

    public static final List<String> SHAPES = Collections.unmodifiableList(
            Arrays.asList("boulder", "shard", "split", "crystal", "comet", "geode", "cluster", "sphere"));

    /** The bowl is this much wider than the meteorite. */
    private static final int RIM = 2;
    /** Free blocks of the protected zone around the bowl. */
    public static final int MARGIN = 2;
    /** Everything this far above the ground is cleared from the bowl. */
    public static final int CLEAR = 6;
    public static final int MAX_SIZE = 16;

    private static final byte SHELL = 1;
    private static final byte CORE = 2;

    public final String shape;
    public final int size;
    /** Largest horizontal distance of a block from the middle. */
    public final int radius;
    public final int bowl;
    public final int depth;
    /** Height of the middle of the body above the ground block. */
    public final int center;
    public final int bottom;
    public final int top;
    public final int core;
    public final int shell;
    private final byte[][][] body; // [dx + radius][dy - low][dz + radius]
    private final int low;

    /** Distance from the middle of the body: up to 1 is inside. */
    private interface Field {
        double at(double x, double y, double z);
    }

    private Form(String shape, int size, byte[][][] grid, int half) {
        this.shape = shape;
        this.size = size;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        double far = 1;
        for (int x = -half; x <= half; x++) {
            for (int y = -half; y <= half; y++) {
                for (int z = -half; z <= half; z++) {
                    if (grid[x + half][y + half][z + half] != 0) {
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                        far = Math.max(far, Math.sqrt(x * x + z * z));
                    }
                }
            }
        }
        radius = (int) Math.ceil(far);
        bowl = radius + (size >= 7 ? RIM + 1 : RIM);
        depth = size == 1 ? 1 : size < 4 ? 2 : (int) Math.round(1 + size * 0.45);
        low = -depth;
        body = new byte[radius * 2 + 1][maxY - minY + 1][radius * 2 + 1];
        for (int x = -radius; x <= radius; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (Math.abs(x) <= half && Math.abs(z) <= half) {
                        body[x + radius][y - minY][z + radius] = grid[x + half][y + half][z + half];
                    }
                }
            }
        }
        dropFloating();
        int cores = 0;
        int shells = 0;
        int highest = 0;
        for (int x = -radius; x <= radius; x++) {
            for (int y = low; y < low + body[0].length; y++) {
                for (int z = -radius; z <= radius; z++) {
                    byte b = at(x, y, z);
                    cores += b == CORE ? 1 : 0;
                    shells += b == SHELL ? 1 : 0;
                    highest = b == 0 ? highest : Math.max(highest, y);
                }
            }
        }
        core = cores;
        shell = shells;
        center = (highest + low) / 2;
        bottom = -depth - 1;
        top = Math.max(CLEAR, highest + 1);
    }

    private byte at(int x, int y, int z) {
        return Math.abs(x) > radius || Math.abs(z) > radius || y < low || y >= low + body[0].length ? 0 : body[x + radius][y - low][z + radius];
    }

    /** Depth of the bowl at this distance from the middle, 0 or less. */
    private int floor(double flat) {
        return (int) -Math.round(depth * (1 - flat / (double) (bowl * bowl)));
    }

    /** Cracks may leave parts in the air: a large part sinks until it stands on something, crumbs are taken away. */
    private void dropFloating() {
        int side = radius * 2 + 1;
        int height = body[0].length;
        boolean[][][] seen = new boolean[side][height][side];
        List<int[]> standing = new ArrayList<>();
        int all = 0;
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                for (int y = 0; y < height; y++) {
                    all += body[x][y][z] != 0 ? 1 : 0;
                    if (body[x][y][z] != 0 && !seen[x][y][z] && y <= ground(x, z)) {
                        standing.addAll(part(x, y, z, seen));
                    }
                }
            }
        }
        byte[][][] out = new byte[side][height][side];
        for (int[] c : standing) {
            out[c[0]][c[1]][c[2]] = body[c[0]][c[1]][c[2]];
        }
        for (int y = 0; y < height; y++) { // the lowest part first
            for (int x = 0; x < side; x++) {
                for (int z = 0; z < side; z++) {
                    if (body[x][y][z] == 0 || seen[x][y][z]) {
                        continue;
                    }
                    List<int[]> part = part(x, y, z, seen);
                    if (part.size() < Math.max(6, all / 40)) {
                        continue;
                    }
                    int down = height;
                    for (int[] c : part) {
                        int under = c[1] - 1;
                        while (under >= ground(c[0], c[2]) && out[c[0]][under][c[2]] == 0) {
                            under--;
                        }
                        down = Math.min(down, c[1] - 1 - under);
                    }
                    for (int[] c : part) {
                        out[c[0]][c[1] - down][c[2]] = body[c[0]][c[1]][c[2]];
                    }
                }
            }
        }
        for (int x = 0; x < side; x++) {
            body[x] = out[x];
        }
    }

    /** The highest place in this column, as an index of the grid, where a block still touches the floor of the crater. */
    private int ground(int x, int z) {
        return Math.max(0, floor((x - radius) * (x - radius) + (z - radius) * (z - radius)) + 1 - low);
    }

    /** All blocks that hang together with this one. */
    private List<int[]> part(int startX, int startY, int startZ, boolean[][][] seen) {
        List<int[]> out = new ArrayList<>();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        seen[startX][startY][startZ] = true;
        next.add(new int[] {startX, startY, startZ});
        while (!next.isEmpty()) {
            int[] c = next.poll();
            out.add(c);
            for (int i = 0; i < 6; i++) {
                int x = c[0] + (i == 0 ? 1 : i == 1 ? -1 : 0);
                int y = c[1] + (i == 2 ? 1 : i == 3 ? -1 : 0);
                int z = c[2] + (i == 4 ? 1 : i == 5 ? -1 : 0);
                if (x >= 0 && y >= 0 && z >= 0 && x < body.length && y < body[0].length && z < body.length && body[x][y][z] != 0 && !seen[x][y][z]) {
                    seen[x][y][z] = true;
                    next.add(new int[] {x, y, z});
                }
            }
        }
        return out;
    }

    /** @param broken whether the impact cracks the body and knocks pieces off it */
    public static Form of(MeteorType t, int size, boolean broken, Random random) {
        List<String> shapes = t.shapes.isEmpty() ? SHAPES : t.shapes;
        return of(shapes.get(random.nextInt(shapes.size())), size, t.veins, broken, random);
    }

    static Form of(String name, int size, double veins, boolean broken, Random r) {
        String shape = name.toLowerCase(Locale.ROOT);
        double s = Math.max(1, Math.min(MAX_SIZE, size));
        int half = (int) Math.ceil(s * 2.1) + 2;
        double grain = Math.max(1, s / 6); // cracks and dents grow with the body
        long seed = r.nextLong();
        Field f;
        double coreAt = 0.5;
        switch (shape) {
            case "sphere":
                f = (x, y, z) -> length(x, y, z) / (s + 0.3);
                break;
            case "shard": {
                f = spike(new double[] {0, -s * 0.35, 0}, tilt(r, 14, 32), s * 2, s * 0.62, r);
                coreAt = 0.4;
                break;
            }
            case "crystal": {
                List<Field> parts = new ArrayList<>();
                double[] base = {0, -s * 0.3, 0};
                parts.add(spike(base, tilt(r, 0, 10), s * 1.95, s * 0.52, r));
                int count = 4 + r.nextInt(3);
                double turn = r.nextDouble() * Math.PI * 2;
                for (int i = 0; i < count; i++) {
                    double angle = turn + Math.PI * 2 * i / count + (r.nextDouble() - 0.5) * 0.5;
                    double lean = Math.toRadians(38 + r.nextInt(25));
                    parts.add(spike(base, new double[] {Math.cos(angle) * Math.sin(lean), Math.cos(lean), Math.sin(angle) * Math.sin(lean)},
                            s * (1.15 + r.nextDouble() * 0.45), s * 0.4, r));
                }
                Field stone = rock(s * 0.65, s * 0.5, s * 0.65, seed);
                parts.add((x, y, z) -> stone.at(x, y + s * 0.35, z));
                f = union(parts);
                coreAt = 0.42;
                break;
            }
            case "comet": {
                double angle = r.nextDouble() * Math.PI * 2;
                double lift = Math.toRadians(22 + r.nextInt(16));
                double[] a = {Math.cos(angle) * Math.cos(lift), Math.sin(lift), Math.sin(angle) * Math.cos(lift)};
                double head = s * 0.85;
                double tail = s * 2.1;
                f = (x, y, z) -> {
                    double px = x + a[0] * s * 0.55; // the head is moved back so that the whole body is over the middle
                    double pz = z + a[2] * s * 0.55;
                    double along = px * a[0] + y * a[1] + pz * a[2];
                    double off = Math.sqrt(Math.max(0, px * px + y * y + pz * pz - along * along));
                    double wide = 1 + 0.3 * (noise(seed, x / (s * 0.5), y / (s * 0.5), z / (s * 0.5)) * 2 - 1);
                    return along <= 0 ? length(px, y, pz) / (head * wide) : along >= tail ? 9
                            : Math.max(along / tail, off / (head * wide * Math.pow(1 - along / tail, 0.75)));
                };
                break;
            }
            case "split": {
                Field stone = rock(s, s * 0.95, s, seed);
                double angle = r.nextDouble() * Math.PI * 2;
                double nx = Math.cos(angle);
                double nz = Math.sin(angle);
                double lean = Math.toRadians(12 + r.nextInt(9));
                double gap = 0.6 + s * 0.14;
                f = (x, y, z) -> {
                    double best = 9;
                    for (int side = -1; side <= 1; side += 2) { // each half is moved away and leans outwards
                        double across = (x * nx + z * nz) * side - gap;
                        double beside = -x * nz + z * nx;
                        double foot = y + s * 0.9;
                        double a = across * Math.cos(lean) - foot * Math.sin(lean);
                        double up = across * Math.sin(lean) + foot * Math.cos(lean) - s * 0.9;
                        if (a > 0.4 * grain * noise(seed + side, beside / 2 / grain, up / 2 / grain, 0)) {
                            best = Math.min(best, stone.at((a * nx) * side - beside * nz, up, (a * nz) * side + beside * nx));
                        }
                    }
                    return best;
                };
                break;
            }
            case "geode": {
                Field stone = rock(s * 1.05, s, s * 1.05, seed);
                double[] open = tilt(r, 25, 60);
                f = (x, y, z) -> {
                    double d = stone.at(x, y, z);
                    double cut = x * open[0] + y * open[1] + z * open[2] + noise(seed, x / 2 / grain, y / 2 / grain, z / 2 / grain) * s * 0.25;
                    return d < 0.52 || cut > s * 0.5 ? 9 : d;
                };
                coreAt = 0.7;
                break;
            }
            case "cluster": {
                List<Field> parts = new ArrayList<>();
                int count = 3 + r.nextInt(2);
                double turn = r.nextDouble() * Math.PI * 2;
                parts.add(rock(s * 0.75, s * 0.75, s * 0.75, seed));
                for (int i = 0; i < count; i++) {
                    double angle = turn + Math.PI * 2 * i / count + (r.nextDouble() - 0.5) * 0.6;
                    double small = s * (0.35 + r.nextDouble() * 0.2);
                    double away = s * 0.8 + small * 0.55;
                    double x0 = Math.cos(angle) * away;
                    double z0 = Math.sin(angle) * away;
                    Field stone = rock(small, small, small, seed + i + 1);
                    parts.add((x, y, z) -> stone.at(x - x0, y + s * 0.7 - small, z - z0));
                }
                f = union(parts);
                break;
            }
            default:
                shape = "boulder";
                f = rock(s * (0.9 + r.nextDouble() * 0.25), s * (0.85 + r.nextDouble() * 0.2), s * (0.9 + r.nextDouble() * 0.25), seed);
        }
        boolean breaks = broken && size > 1;
        double[][] cracks = new double[!breaks || shape.equals("split") || shape.equals("geode") || shape.equals("cluster") ? 0 : size >= 5 ? 2 : 1][];
        double crackAngle = r.nextDouble() * Math.PI;
        for (int i = 0; i < cracks.length; i++) {
            double angle = crackAngle + i * (Math.PI / 2 + (r.nextDouble() - 0.5) * 0.7);
            cracks[i] = new double[] {Math.cos(angle), (r.nextDouble() - 0.5) * 0.4, Math.sin(angle), (r.nextDouble() - 0.5) * s * 0.3};
        }
        double[][] chips = new double[breaks ? Math.min(5, 1 + size / 3) : 0][]; // where the flying pieces came from
        for (int i = 0; i < chips.length; i++) {
            double[] d = tilt(r, 35, 95);
            chips[i] = new double[] {d[0] * s, d[1] * s, d[2] * s, s * (0.28 + r.nextDouble() * 0.17)};
        }
        byte[][][] grid = new byte[half * 2 + 1][half * 2 + 1][half * 2 + 1];
        for (int x = -half; x <= half; x++) {
            for (int y = -half; y <= half; y++) {
                for (int z = -half; z <= half; z++) {
                    double d = f.at(x, y, z);
                    if (d > 1) {
                        continue;
                    }
                    double crack = 9;
                    for (double[] c : cracks) {
                        double wave = (noise(seed + 77, x / 2.5 / grain, y / 2.5 / grain, z / 2.5 / grain) - 0.5) * 2.4 * grain;
                        crack = Math.min(crack, Math.abs(x * c[0] + y * c[1] + z * c[2] + c[3] + wave) - (0.35 + 0.45 * (y + s) / (2 * s)) * grain);
                    }
                    boolean gone = crack < 0;
                    for (double[] c : chips) {
                        gone |= length(x - c[0], y - c[1], z - c[2]) < c[3];
                    }
                    if (!gone) {
                        boolean inner = d <= coreAt || r.nextDouble() * 100 < veins || crack < 1 && r.nextInt(100) < 20;
                        grid[x + half][y + half][z + half] = inner ? CORE : SHELL;
                    }
                }
            }
        }
        if (grid[half][half][half] == 0 && size <= 2) {
            grid[half][half][half] = CORE; // a tiny one never loses everything
        }
        return new Form(shape, size, grid, half);
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** A direction that leans from straight up by an angle between the two, in degrees. */
    private static double[] tilt(Random r, int min, int max) {
        double lean = Math.toRadians(min + r.nextDouble() * (max - min));
        double angle = r.nextDouble() * Math.PI * 2;
        return new double[] {Math.cos(angle) * Math.sin(lean), Math.cos(lean), Math.sin(angle) * Math.sin(lean)};
    }

    private static Field union(List<Field> parts) {
        return (x, y, z) -> {
            double best = 9;
            for (Field p : parts) {
                best = Math.min(best, p.at(x, y, z));
            }
            return best;
        };
    }

    /** A ragged ellipsoid. */
    private static Field rock(double a, double b, double c, long seed) {
        double grain = Math.max(1.4, a * 0.55);
        return (x, y, z) -> {
            double rough = noise(seed, x / grain, y / grain, z / grain) * 0.7 + noise(seed + 9, x / grain * 2.3, y / grain * 2.3, z / grain * 2.3) * 0.3;
            return length(x / (a + 0.3), y / (b + 0.3), z / (c + 0.3)) / (1 + 0.45 * (rough * 2 - 1));
        };
    }

    /** A pointed six-sided crystal that grows from a point along a direction. */
    private static Field spike(double[] from, double[] a, double length, double wide, Random r) {
        double[] u = Math.abs(a[1]) < 0.9 ? new double[] {-a[2], 0, a[0]} : new double[] {0, a[2], -a[1]};
        double n = length(u[0], u[1], u[2]);
        double turn = r.nextDouble() * Math.PI / 3;
        double[] cos = new double[6];
        double[] sin = new double[6];
        for (int i = 0; i < 6; i++) {
            cos[i] = Math.cos(turn + Math.PI / 3 * i);
            sin[i] = Math.sin(turn + Math.PI / 3 * i);
        }
        double[] v = {(a[1] * u[2] - a[2] * u[1]) / n, (a[2] * u[0] - a[0] * u[2]) / n, (a[0] * u[1] - a[1] * u[0]) / n};
        return (x, y, z) -> {
            double px = x - from[0];
            double py = y - from[1];
            double pz = z - from[2];
            double along = px * a[0] + py * a[1] + pz * a[2];
            double back = wide * 1.3;
            if (along > length || along < -back) {
                return 9;
            }
            double p = (px * u[0] + py * u[1] + pz * u[2]) / n;
            double q = px * v[0] + py * v[1] + pz * v[2];
            double side = 0;
            for (int i = 0; i < 6; i++) {
                side = Math.max(side, p * cos[i] + q * sin[i]);
            }
            double limit = along < 0 ? wide * (1 + along / back * 0.6) : wide * Math.pow(1 - along / length, 0.8);
            return side / Math.max(0.55, limit);
        };
    }

    /** Smooth random values from 0 to 1. */
    static double noise(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int z0 = (int) Math.floor(z);
        double fx = smooth(x - x0);
        double fy = smooth(y - y0);
        double fz = smooth(z - z0);
        double out = 0;
        for (int i = 0; i < 8; i++) {
            int dx = i & 1;
            int dy = i >> 1 & 1;
            int dz = i >> 2;
            out += hash(seed, x0 + dx, y0 + dy, z0 + dz) * (dx == 1 ? fx : 1 - fx) * (dy == 1 ? fy : 1 - fy) * (dz == 1 ? fz : 1 - fz);
        }
        return out;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double hash(long seed, int x, int y, int z) {
        long h = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 11) / (double) (1L << 53);
    }

    /** How many blocks one blow takes on average: near the end there are fewer neighbours left to fall off. */
    static double blocksPerBlow(int crumble) {
        return 1 + crumble * 0.85;
    }

    /** What one whole meteorite with its pieces pays on average, in the given currency. */
    public static double expectedMoney(MeteorType t, String currency) {
        double core = t.coreLoot.expectedMoney(currency);
        double shell = t.shellLoot.expectedMoney(currency);
        if (core <= 0 && shell <= 0) {
            return 0;
        }
        List<String> shapes = t.shapes.isEmpty() ? SHAPES : t.shapes;
        double sum = 0;
        for (String name : shapes) {
            Form f = of(name, t.size, t.veins, true, new Random(name.hashCode()));
            double pieces = Pieces.count(t.size) * Pieces.average(t.size);
            sum += ((f.core + pieces * Pieces.CORE) * core + (f.shell + pieces * (1 - Pieces.CORE)) * shell) / blocksPerBlow(t.crumble);
        }
        return sum / shapes.size();
    }

    /** Front view and view from above, for tests. */
    String picture() {
        StringBuilder out = new StringBuilder();
        for (int y = top; y >= low; y--) {
            StringBuilder above = new StringBuilder();
            for (int x = -radius; x <= radius; x++) {
                char c = ' ';
                for (int z = radius; z >= -radius; z--) {
                    c = at(x, y, z) == CORE ? '@' : at(x, y, z) == SHELL ? (z > 1 ? '.' : z > -2 ? 'o' : '#') : c;
                }
                out.append(c).append(c);
                char d = ' ';
                int z = top - y - radius;
                for (int h = low; h <= top && z <= radius; h++) {
                    d = at(x, h, z) == CORE ? '@' : at(x, h, z) == SHELL ? (h < center ? '.' : 'o') : d;
                }
                above.append(d).append(d);
            }
            out.append("   |   ").append(above).append('\n');
        }
        return out.toString();
    }

    /**
     * Small copy of the body for the flight: {dx, dy, dz, 1 for the core} from its middle. Of a big one
     * only the outside, as large as the limit allows, so that it has no holes.
     */
    public List<int[]> small(int limit, Random random) {
        if (size >= 7) {
            for (double step = 2; ; step += 0.1) {
                List<int[]> out = outside(step);
                if (out.size() <= limit) {
                    return out;
                }
            }
        }
        List<int[]> out = new ArrayList<>();
        int step = size <= 2 ? 1 : 2;
        for (int x = -radius / step; x <= radius / step; x++) {
            for (int y = (low - center) / step; y <= (top - center) / step; y++) {
                for (int z = -radius / step; z <= radius / step; z++) {
                    byte b = at(x * step, y * step + center, z * step);
                    if (b != 0) {
                        out.add(new int[] {x, y, z, b == CORE ? 1 : 0});
                    }
                }
            }
        }
        Collections.shuffle(out, random);
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    private List<int[]> outside(double step) {
        int side = (int) (radius / step);
        int half = (int) (Math.max(top - center, center - low) / step) + 1;
        byte[][][] copy = new byte[side * 2 + 3][half * 2 + 3][side * 2 + 3];
        for (int x = -side; x <= side; x++) {
            for (int y = -half; y <= half; y++) {
                for (int z = -side; z <= side; z++) {
                    copy[x + side + 1][y + half + 1][z + side + 1] = at((int) Math.round(x * step), (int) Math.round(y * step) + center, (int) Math.round(z * step));
                }
            }
        }
        List<int[]> out = new ArrayList<>();
        for (int x = 1; x <= side * 2 + 1; x++) {
            for (int y = 1; y <= half * 2 + 1; y++) {
                for (int z = 1; z <= side * 2 + 1; z++) {
                    if (copy[x][y][z] != 0 && (copy[x - 1][y][z] == 0 || copy[x + 1][y][z] == 0 || copy[x][y - 1][z] == 0
                            || copy[x][y + 1][z] == 0 || copy[x][y][z - 1] == 0 || copy[x][y][z + 1] == 0)) {
                        out.add(new int[] {x - side - 1, y - half - 1, z - side - 1, copy[x][y][z] == CORE ? 1 : 0});
                    }
                }
            }
        }
        return out;
    }

    /** @param x,y,z the ground block in the middle */
    public List<Cell> cells(MeteorType t, int x, int y, int z, Random random) {
        Map<Material, String> names = new HashMap<>();
        String air = name(names, Material.AIR);
        List<Cell> out = new ArrayList<>();
        for (int dx = -bowl; dx <= bowl; dx++) {
            for (int dz = -bowl; dz <= bowl; dz++) {
                double flat = dx * dx + dz * dz;
                boolean inBowl = flat <= (bowl + 0.3) * (bowl + 0.3);
                int floor = floor(flat);
                for (int dy = bottom; dy <= top; dy++) {
                    byte b = at(dx, dy, dz);
                    if (b != 0) {
                        Material m = (b == CORE ? t.core : t.shell).pick(random);
                        out.add(new Cell(x + dx, y + dy, z + dz, name(names, m), b == CORE ? Cell.Kind.CORE : Cell.Kind.SHELL));
                    } else if (inBowl && dy > floor) {
                        out.add(new Cell(x + dx, y + dy, z + dz, air, Cell.Kind.AIR));
                    } else if (inBowl && dy == floor && !t.crater.isEmpty() && random.nextInt(100) < 75) {
                        out.add(new Cell(x + dx, y + dy, z + dz, name(names, t.crater.pick(random)), Cell.Kind.CRATER));
                    }
                }
            }
        }
        return out;
    }

    private static String name(Map<Material, String> names, Material m) {
        return names.computeIfAbsent(m, k -> k.createBlockData().getAsString());
    }
}
