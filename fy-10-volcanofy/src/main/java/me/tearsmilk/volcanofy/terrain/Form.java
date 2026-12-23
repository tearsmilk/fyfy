package me.tearsmilk.volcanofy.terrain;

import java.util.ArrayList;
import java.util.List;

/**
 * The bare relief of a mountain over flat ground: for every column its height and, inside a crater, the
 * level of the lava. The same seed gives the same mountain. No Bukkit here, so it can be tested and drawn.
 */
public final class Form {

    public static final double NONE = -1;

    public final int radius;
    public final int foot;
    /** Half the side of the square of columns: radius + foot. */
    public final int reach;
    public final double height;
    /** Height of the surface over the ground, 0 outside the mountain. */
    public final double[] rise;
    /** Level of the lava over the ground, or NONE. */
    public final double[] lake;
    /** 0 at the peak side, 1 at the edge of the mountain, more on the scorched foot. */
    public final double[] far;
    /** Middles of the craters {dx, dz}, the main one first. */
    public final List<int[]> vents = new ArrayList<>();

    private final Shape shape;
    private final Noise noise;
    private final double crater;
    private final double rough;
    private final double turn;
    private final double phase;
    private final double[][] peaks;

    /** @param crater radius of the crater as a part of the mountain's radius @param rough 0 = smooth, 1 = usual, 2 = wild */
    public Form(Shape shape, int radius, int height, int foot, double crater, double rough, long seed) {
        this.shape = shape;
        this.radius = radius;
        this.foot = foot;
        this.reach = radius + foot;
        this.height = height;
        this.crater = Math.max(crater, 2.6 / radius);
        this.rough = rough;
        this.noise = new Noise(seed);
        this.turn = noise.white(1, 2, 3) * Math.PI * 2;
        this.phase = noise.white(4, 5, 6) * 100;
        double c = Math.cos(turn);
        double s = Math.sin(turn);
        this.peaks = shape == Shape.TWINS
                ? new double[][]{{c * 0.33, s * 0.33, 1, 0.66}, {-c * 0.42, -s * 0.42, 0.7, 0.55}} : new double[][]{{0, 0, 1, 1}};
        int side = side();
        rise = new double[side * side];
        lake = new double[side * side];
        far = new double[side * side];
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                column(dx, dz);
            }
        }
        double highest = 0.01;
        for (double r : rise) {
            highest = Math.max(highest, r);
        }
        for (int i = 0; i < rise.length; i++) { // craters cut the tip off: the rim gets the wanted height
            rise[i] *= height / highest;
            lake[i] = lake[i] == NONE ? NONE : lake[i] * height / highest;
        }
        for (double[] p : peaks) {
            vents.add(new int[]{(int) Math.round(p[0] * radius), (int) Math.round(p[1] * radius)});
        }
        if (shape == Shape.RIFT) {
            for (double at : new double[]{-0.4, 0.4}) {
                double u = at * radius;
                double v = crack(u / radius) * radius;
                vents.add(new int[]{(int) Math.round(u * c - v * s), (int) Math.round(u * s + v * c)});
            }
        }
        flood();
    }

    boolean shapeHasPools() {
        return shape == Shape.TERRACES;
    }

    public int side() {
        return 2 * reach + 1;
    }

    public int index(int dx, int dz) {
        return (dx + reach) * side() + dz + reach;
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    private static double step(double from, double to, double v) {
        double t = clamp((v - from) / (to - from));
        return t * t * (3 - 2 * t);
    }

    /** The winding middle line of a rift. */
    private double crack(double u) {
        return Math.sin(u * 4 + phase) * 0.06 + Math.sin(u * 9.7 + phase * 2) * 0.025;
    }

    private void column(int dx, int dz) {
        int i = index(dx, dz);
        double nx = dx;
        double nz = dz;
        if (shape == Shape.COLUMNS) { // every column of stone is flat: ask for its middle
            double[] m = hexagon(dx, dz);
            nx = m[0];
            nz = m[1];
        }
        // the outline wobbles inwards only, so the mountain never leaves its radius
        double wobble = 1.02 + (0.16 + 0.1 * rough) * (noise.fractal(nx / 11.0 + phase, nz / 11.0) * 0.5 + 0.5);
        double x = nx / radius * wobble;
        double z = nz / radius * wobble;
        double r = Math.sqrt(x * x + z * z);
        double angle = Math.atan2(z, x);
        // furrows washed out by rain: they start under the rim and widen downwards
        double furrow = noise.fractal(Math.cos(angle) * 2.6 + 50, Math.sin(angle) * 2.6 + r * 0.8);
        double h;
        double level = NONE;
        far[i] = Math.sqrt((double) dx * dx + dz * dz) / radius * wobble;
        switch (shape) {
            case SHIELD: {
                h = 0.92 * Math.pow(clamp(1 - r * r), 1.1) + 0.08 * step(1, 0.85, r);
                double[] bowl = bowl(h, r, crater, 0.92 * Math.pow(1 - crater * crater, 1.1) + 0.08, 0.30, 0.78);
                h = bowl[0];
                level = bowl[1];
                break;
            }
            case CALDERA: {
                double ring = 0.62;
                double top = 0.85 + 0.2 * noise.fractal(Math.cos(angle) * 1.7 - 20, Math.sin(angle) * 1.7);
                double outer = Math.pow(clamp((1 - r) / (1 - ring)), 1.25);
                double inner = 0.22 + 0.78 * step(ring - 0.17, ring, r);
                double cone = 0.95 * Math.pow(clamp(1 - r / 0.3), 0.9);
                h = Math.max(r > ring ? outer * top : inner * top, r < ring ? cone : 0);
                double mouth = 0.085;
                if (r < mouth) {
                    h = 0.95 * Math.pow(1 - mouth / 0.3, 0.9) - 0.14;
                    level = h + 0.09;
                } else if (r < ring - 0.02) {
                    level = 0.34;
                }
                break;
            }
            case TWINS: {
                h = 0.20 * Math.pow(clamp(1 - r), 0.8);
                for (double[] p : peaks) {
                    double d = Math.hypot(x - p[0], z - p[1]) / p[3];
                    double cone = p[2] * Math.pow(clamp(1 - d), 1.3);
                    double mouth = crater * 0.75 / p[3];
                    double[] bowl = bowl(cone, d, mouth, p[2] * Math.pow(1 - mouth, 1.3), 0.2, 0.55);
                    if (d < mouth) {
                        h = bowl[0];
                        level = bowl[1];
                    } else if (bowl[0] > h) {
                        h = bowl[0];
                    }
                }
                break;
            }
            case NEEDLE: {
                double skirt = 0.34 * Math.pow(clamp(1 - r), 1.4);
                double thick = 0.30 + 0.05 * noise.fractal(Math.cos(angle) * 2 + 9, Math.sin(angle) * 2);
                double needle = r < thick ? 1 - 0.55 * Math.pow(r / thick, 3.2) : 0;
                h = Math.max(skirt, needle);
                double mouth = Math.min(thick * 0.75, Math.max(crater * 0.62, 2.4 / radius));
                double[] bowl = bowl(h, r, mouth, 1 - 0.55 * Math.pow(mouth / thick, 3.2), 0.12, 0.5);
                h = bowl[0];
                level = bowl[1];
                break;
            }
            case RIFT: {
                double c = Math.cos(turn);
                double s = Math.sin(turn);
                double u = x * c + z * s;
                double v = -x * s + z * c;
                double d = Math.sqrt(u * u + v * v / 0.3);
                far[i] = Math.max(d, r);
                double crest = 0.8 + 0.28 * noise.fractal(u * 3 + 70, 3);
                h = crest * Math.pow(clamp(1 - d), 0.85);
                double off = Math.abs(v - crack(u));
                double width = crater * 0.42 * (1 - Math.pow(Math.min(1, Math.abs(u) / 0.62), 3));
                if (off < width) {
                    h = 0.30;
                    level = 0.47;
                }
                break;
            }
            case COLUMNS: {
                h = Math.pow(clamp(1 - r), 0.95);
                double[] bowl = bowl(h, r, crater, Math.pow(1 - crater, 0.95), 0.24, 0.6);
                h = bowl[0];
                level = bowl[1];
                if (level == NONE && r < 1) {
                    h = Math.max(1.0 / height, h + (noise.white((int) Math.round(nx * 3), 77, (int) Math.round(nz * 3)) - 0.45) * 0.24 * (0.4 + r));
                }
                break;
            }
            case TERRACES: {
                h = Math.pow(clamp(1 - r), 0.85);
                double bend = 0.05 * noise.fractal(dx / 6.0 + 3, dz / 6.0);
                double steps = Math.max(3, Math.round(height / 3));
                double[] bowl = bowl(h, r, crater, Math.pow(1 - crater, 0.85), 0.18, 0.6);
                if (bowl[1] != NONE) {
                    h = bowl[0];
                    level = bowl[1];
                } else {
                    double at = (h + bend) * steps;
                    double base = Math.floor(at);
                    double part = at - base;
                    h = clamp((base + step(0, 0.3, part)) / steps);
                    if (r >= 1) {
                        h = 0;
                    }
                }
                break;
            }
            case BREACH: {
                h = Math.pow(clamp(1 - r), 1.15);
                double mouth = Math.pow(1 - crater, 1.15);
                double side = Math.abs(Math.atan2(Math.sin(angle - turn), Math.cos(angle - turn)));
                double gone = step(0.55, 0.22, side) * step(0.02, crater, r);
                double[] bowl = bowl(h, r, crater, mouth, 0.42, 0.25);
                h = bowl[0];
                level = bowl[1];
                double channel = Math.max(0, mouth - 0.38) * clamp((1 - r) / (1 - crater));
                h = Math.min(h, h * (1 - gone) + Math.min(h, channel) * gone);
                break;
            }
            case CROWN: {
                h = Math.pow(clamp(1 - Math.pow(r, 1.7)), 1.2) * 0.8;
                double edge = Math.pow(1 - Math.pow(crater, 1.7), 1.2) * 0.8;
                double[] bowl = bowl(h, r, crater, edge, 0.26, 0.5);
                h = bowl[0];
                level = bowl[1];
                double teeth = Math.max(0, Math.sin(angle * 7 + phase + furrow)) * step(crater * 0.95, crater * 1.25, r) * step(crater * 2.2, crater * 1.35, r);
                if (level == NONE) {
                    h += 0.24 * teeth;
                }
                break;
            }
            default: {
                h = Math.pow(clamp(1 - r), 1.35);
                double[] bowl = bowl(h, r, crater, Math.pow(1 - crater, 1.35), 0.22, 0.5);
                h = bowl[0];
                level = bowl[1];
            }
        }
        if (h > 0 && level == NONE && shape != Shape.COLUMNS && shape != Shape.TERRACES) {
            double slope = 4 * clamp(r) * clamp(1 - r);
            h += rough * (0.10 * furrow * slope + 0.05 * noise.fractal(dx / 4.0, dz / 4.0) * clamp((1 - r) * 5));
        }
        rise[i] = far[i] >= 1.02 && shape != Shape.COLUMNS || r >= 1 ? 0 : Math.max(0, h) * height;
        lake[i] = level == NONE || r >= 1 ? NONE : level * height;
        if (lake[i] != NONE && lake[i] < rise[i] + 0.5) {
            lake[i] = NONE;
        }
    }

    /** A round crater cut into a slope. @return height of the ground, level of the lava or NONE */
    private double[] bowl(double h, double r, double mouth, double edge, double depth, double fill) {
        double deep = Math.max(depth, 3.2 / height); // a small mountain has a crater too
        if (r >= mouth) {
            return new double[]{h, NONE};
        }
        double t = r / mouth;
        double floor = edge - deep * (1 - t * t * t);
        double level = edge - deep * (1 - fill);
        return new double[]{floor, floor < level ? level : NONE};
    }

    /** Middle of the six-sided column a place belongs to. */
    private double[] hexagon(int dx, int dz) {
        double size = 2.3;
        double w = size * Math.sqrt(3);
        double best = Double.MAX_VALUE;
        double[] at = new double[2];
        int row = (int) Math.round(dz / (1.5 * size));
        for (int j = row - 1; j <= row + 1; j++) {
            double shift = (j & 1) == 0 ? 0 : w / 2;
            int col = (int) Math.round((dx - shift) / w);
            for (int k = col - 1; k <= col + 1; k++) {
                double cx = k * w + shift + (noise.white(k, 31, j) - 0.5) * 1.1;
                double cz = j * 1.5 * size + (noise.white(k, 37, j) - 0.5) * 1.1;
                double d = (cx - dx) * (cx - dx) + (cz - dz) * (cz - dz);
                if (d < best) {
                    best = d;
                    at[0] = cx;
                    at[1] = cz;
                }
            }
        }
        return at;
    }

    /** One level per lake, and walls around it that are never lower than the lava. */
    private void flood() {
        int side = side();
        boolean[] seen = new boolean[lake.length];
        for (int start = 0; start < lake.length; start++) {
            if (lake[start] == NONE || seen[start]) {
                continue;
            }
            List<Integer> one = new ArrayList<>(); // columns of the same lake
            one.add(start);
            seen[start] = true;
            double level = height * 2;
            for (int k = 0; k < one.size(); k++) {
                int i = one.get(k);
                level = Math.min(level, Math.max(1, Math.round(lake[i])));
                for (int n : new int[]{i - 1, i + 1, i - side, i + side}) {
                    if (n >= 0 && n < lake.length && lake[n] != NONE && !seen[n]) {
                        seen[n] = true;
                        one.add(n);
                    }
                }
            }
            for (int i : one) {
                lake[i] = level;
                rise[i] = Math.min(Math.round(rise[i]), level - 1);
            }
        }
        for (int dx = 1 - reach; dx < reach; dx++) {
            for (int dz = 1 - reach; dz < reach; dz++) {
                int i = index(dx, dz);
                if (lake[i] == NONE) {
                    continue;
                }
                for (int n : new int[]{i - 1, i + 1, i - side, i + side}) {
                    if (lake[n] == NONE && Math.round(rise[n]) < lake[i]) {
                        rise[n] = lake[i];
                    }
                }
            }
        }
    }
}
