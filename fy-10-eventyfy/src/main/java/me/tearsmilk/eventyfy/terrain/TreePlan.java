package me.tearsmilk.eventyfy.terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A snowy hill with a big Christmas tree under a glass dome, laid over real land. No Bukkit: runs on any thread.
 * <p>
 * The hill can be walked everywhere: no step is higher than one block. Four entrances lead through the glass, a path goes
 * from each to the tree. Growth: the hill, the tree from the trunk to the star, the small things, the glass from the ground up.
 */
final class TreePlan {

    private static final int DEEPEST = 24;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Sizes and blocks. */
    static final class Style {
        /** Radius of the hill. */
        int radius = 26;
        /** Even snow between the hill and the glass. */
        int field = 12;
        int hill = 10;
        int tree = 23;
        /** Snow outside the dome. */
        int foot = 5;
        int ribs = 8;
        int presents = 56;
        /** Things on the hill, 1 = as many as look good. */
        double decor = 1;
        Mix snow = Mix.of(Arrays.asList("SNOW_BLOCK 12", "PACKED_ICE 0.4"));
        Mix core = Mix.of(Arrays.asList("SNOW_BLOCK 2", "STONE"));
        Mix path = Mix.of(Arrays.asList("SPRUCE_PLANKS 3", "STRIPPED_SPRUCE_WOOD 2"));
        Mix frame = Mix.of(Collections.singletonList("SPRUCE_PLANKS"));
        Mix base = Mix.of(Arrays.asList("DARK_OAK_PLANKS"));
        Mix glass = Mix.of(Arrays.asList("GLASS 14", "WHITE_STAINED_GLASS", "LIGHT_BLUE_STAINED_GLASS"));
        Mix trunk = Mix.of(Collections.singletonList("SPRUCE_WOOD"));
        Mix leaves = Mix.of(Collections.singletonList("SPRUCE_LEAVES"));
        Mix balls = Mix.of(Arrays.asList("RED_CONCRETE 4", "YELLOW_CONCRETE 2", "BLUE_CONCRETE", "MAGENTA_CONCRETE"));
        Mix lights = Mix.of(Arrays.asList("SHROOMLIGHT|GLOWSTONE 3", "SEA_LANTERN"));
        /** Lamps while they are dark. */
        Mix dark = Mix.of(Collections.singletonList("BROWN_TERRACOTTA"));
        Mix star = Mix.of(Collections.singletonList("GLOWSTONE"));
        Mix sweet = Mix.of(Arrays.asList("RED_CONCRETE", "WHITE_CONCRETE"));

        /** The same place, smaller. */
        Style scaled(double k) {
            Style s = new Style();
            s.radius = (int) Math.max(16, Math.round(radius * k));
            s.field = (int) Math.round(field * k);
            s.hill = (int) Math.max(2, Math.round(hill * k));
            s.tree = (int) Math.max(12, Math.round(tree * k));
            s.foot = (int) Math.round(foot * k);
            s.presents = (int) Math.max(5, Math.round(presents * k));
            s.ribs = ribs;
            s.decor = decor;
            s.snow = snow;
            s.core = core;
            s.path = path;
            s.frame = frame;
            s.base = base;
            s.glass = glass;
            s.trunk = trunk;
            s.leaves = leaves;
            s.balls = balls;
            s.lights = lights;
            s.dark = dark;
            s.star = star;
            s.sweet = sweet;
            return s;
        }
    }

    private final Style style;
    private final Land land;
    private final Noise noise;
    /** Radius of the dome. */
    private final int radius;
    private final int reach;
    private final int side;
    private final int[] ground;
    private final int[] surface;
    /** Top glass block of every column of the dome. */
    private final int[] roof;
    /** Something stands on this column. */
    private final boolean[] taken;
    private final boolean[] path;
    /** The way around the big present: nothing is put here. */
    private final boolean[] clear;
    /** Can be reached on foot from the tree. */
    private boolean[] open;
    private final Map<Long, int[]> cells = new LinkedHashMap<>();
    private final Map<String, Integer> index = new HashMap<>();
    private final List<String> palette = new ArrayList<>();
    private final double treeRadius;
    private int top;
    private int lift;

    private TreePlan(Style style, Land land, long seed) {
        this.style = style;
        this.land = land;
        this.noise = new Noise(seed * 31 + 11);
        this.radius = style.radius + style.field;
        this.reach = radius + style.foot;
        this.side = 2 * reach + 1;
        this.ground = new int[side * side];
        this.surface = new int[side * side];
        this.roof = new int[side * side];
        this.taken = new boolean[side * side];
        this.path = new boolean[side * side];
        this.clear = new boolean[side * side];
        this.treeRadius = Math.min(style.tree * 0.42, style.radius * 0.42);
    }

    /** Biggest height over the ground block in the middle; the land may lift it a little more, see {@link #LIFT}. */
    static int height(Style s) {
        return s.hill + s.tree + 8 + LIFT;
    }

    /** The dome goes up at most so far when the land around is higher than in the middle. */
    static final int LIFT = 8;

    static Plan of(Style style, Land land, long seed) {
        return new TreePlan(style, land, seed).build();
    }

    private Plan build() {
        relief();
        dome();
        List<int[]> doors = doors();
        tree();
        reach();
        int[] big = bigPresent();
        decor(doors);
        reach();
        List<int[]> spots = spots(big, doors);
        fill();
        Plan plan = new Plan(reach, land, new ArrayList<>(cells.values()), palette, ground, surface);
        plan.doors.addAll(doors);
        plan.spots.addAll(spots);
        plan.roomy = big != null;
        plan.star = new int[]{0, top, 0};
        plan.vents.add(foot());
        return plan;
    }

    /** A free place next to the trunk. */
    private int[] foot() {
        for (int d = 2; d <= 4; d++) {
            for (int[] s : SIDES) {
                int i = column(s[0] * d, s[1] * d);
                if (open[i]) {
                    return new int[]{s[0] * d, surface[i] + 1, s[1] * d};
                }
            }
        }
        return new int[]{0, top + 1, 0};
    }

    // ---- columns ---------------------------------------------------------------------

    private int column(int dx, int dz) {
        return (dx + reach) * side + dz + reach;
    }

    private boolean inside(int dx, int dz) {
        return Math.abs(dx) <= reach && Math.abs(dz) <= reach;
    }

    /** Under the glass, the glass itself included. */
    private boolean under(int dx, int dz) {
        return dx * dx + dz * dz <= (radius + 0.5) * (radius + 0.5);
    }

    /** On the strip that leads out through an entrance. */
    private boolean corridor(int dx, int dz, int wide) {
        return Math.min(Math.abs(dx), Math.abs(dz)) <= wide && Math.max(Math.abs(dx), Math.abs(dz)) > radius - 6;
    }

    private void relief() {
        boolean[] soft = new boolean[surface.length];
        int far = Math.max(1, style.radius - 6);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int i = column(dx, dz);
                int g = land.ground(dx, dz);
                if (g == Land.NO_GROUND || g < -DEEPEST) {
                    ground[i] = surface[i] = Land.NO_GROUND;
                    continue;
                }
                ground[i] = surface[i] = g;
                double d = Math.hypot(dx, dz);
                soft[i] = under(dx, dz) || corridor(dx, dz, 1);
                if (!under(dx, dz)) {
                    continue;
                }
                double t = Math.max(0, Math.min(1, (d - 3.5) / (far - 3.5)));
                double slope = 1 - t * t * (3 - 2 * t);
                double waves = (d > style.radius ? 1.2 : 1.9) * noise.fractal(dx / 9.0, dz / 9.0) * Math.min(1, 3 * t) * Math.min(1, (radius - d) / 6);
                double rise = style.hill * slope + waves + g * t;
                surface[i] = Math.max(g, (int) Math.round(rise));
            }
        }
        for (boolean again = true; again; ) { // no step higher than one block
            again = false;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int i = column(dx, dz);
                    if (!soft[i] || surface[i] == Land.NO_GROUND) {
                        continue;
                    }
                    for (int[] s : SIDES) {
                        int x = dx + s[0];
                        int z = dz + s[1];
                        if (inside(x, z) && soft[column(x, z)] && surface[column(x, z)] != Land.NO_GROUND && surface[column(x, z)] - 1 > surface[i]) {
                            surface[i] = surface[column(x, z)] - 1;
                            again = true;
                        }
                    }
                }
            }
        }
    }

    // ---- the dome --------------------------------------------------------------------

    private double curve(double d) {
        return Math.sqrt(Math.max(0, 1 - Math.pow(d / (radius + 0.5), 2.3)));
    }

    private void dome() {
        int high = style.hill + style.tree + 7;
        for (int dx = -radius; dx <= radius; dx++) { // enough room for the head everywhere, also where the land is high
            for (int dz = -radius; dz <= radius; dz++) {
                if (under(dx, dz) && Math.hypot(dx, dz) < radius - 1 && surface[column(dx, dz)] != Land.NO_GROUND) {
                    lift = Math.max(lift, surface[column(dx, dz)] + 5 - (int) Math.round(high * curve(Math.hypot(dx, dz))));
                }
            }
        }
        lift = Math.min(LIFT, lift);
        Arrays.fill(roof, Land.NO_GROUND);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (under(dx, dz)) {
                    int i = column(dx, dz);
                    roof[i] = lift + Math.max(4, (int) Math.round(high * curve(Math.hypot(dx, dz))));
                    if (surface[i] != Land.NO_GROUND) { // a cliff at the wall: the glass climbs over it
                        roof[i] = Math.max(roof[i], surface[i] + 4);
                    }
                }
            }
        }
        for (int[] s : SIDES) { // room for the entrances
            int h = doorstep(s);
            for (int d = radius - 7; h != Land.NO_GROUND && d <= radius; d++) {
                for (int w = -2; w <= 2; w++) {
                    int i = column(s[0] * d + s[1] * w, s[1] * d + s[0] * w);
                    roof[i] = Math.max(roof[i], h + 6);
                }
            }
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int i = column(dx, dz);
                if (roof[i] == Land.NO_GROUND || surface[i] == Land.NO_GROUND) {
                    continue;
                }
                int low = roof[i];
                boolean edge = false;
                for (int[] s : SIDES) {
                    int n = inside(dx + s[0], dz + s[1]) ? roof[column(dx + s[0], dz + s[1])] : Land.NO_GROUND;
                    edge |= n == Land.NO_GROUND;
                    low = n == Land.NO_GROUND ? low : Math.min(low, n + 1);
                }
                low = edge ? surface[i] + 1 : Math.max(surface[i] + 1, low);
                double angle = Math.atan2(dz, dx) / Math.PI / 2 * style.ribs;
                boolean rib = Math.abs(angle - Math.round(angle)) * Math.PI * 2 / style.ribs * Math.hypot(dx, dz) < 0.75;
                for (int y = low; y <= roof[i]; y++) {
                    boolean ring = edge && y <= Math.max(surface[i], 0) + 1;
                    double when = 0.6 + 0.38 * Math.max(0, Math.min(1, (y - Math.min(0, surface[i])) / (double) (high + lift)));
                    put(dx, y, dz, ring || rib ? Role.FRAME : Role.GLASS, (ring ? style.base : rib ? style.frame : style.glass).pick(roll(dx, y, dz)), when);
                }
            }
        }
        for (int dx = -2; dx <= 2; dx++) { // a crown where the ribs meet
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 2) {
                    put(dx, roof[column(dx, dz)], dz, Role.FRAME, style.base.pick(0.5), 0.98);
                }
            }
        }
    }

    /** The highest floor in an entrance, NO_GROUND when there can be none. */
    private int doorstep(int[] s) {
        int h = Integer.MIN_VALUE;
        for (int d = radius - 5; d <= radius; d++) {
            for (int w = -1; w <= 1; w++) {
                int g = surface[column(s[0] * d + s[1] * w, s[1] * d + s[0] * w)];
                if (g == Land.NO_GROUND) {
                    return g;
                }
                h = Math.max(h, g);
            }
        }
        return h;
    }

    /** Three blocks wide, four high, framed; the floor is {@link #relief}'s work. */
    private List<int[]> doors() {
        List<int[]> doors = new ArrayList<>();
        for (int[] s : SIDES) {
            int h = doorstep(s);
            if (h == Land.NO_GROUND) {
                continue;
            }
            for (int d = radius - 7; d <= reach; d++) {
                for (int w = -2; w <= 2; w++) {
                    int x = s[0] * d + s[1] * w;
                    int z = s[1] * d + s[0] * w;
                    int i = column(x, z);
                    if (surface[i] == Land.NO_GROUND) {
                        continue;
                    }
                    boolean post = Math.abs(w) == 2;
                    for (int y = surface[i] + 1; y <= h + 5; y++) {
                        long key = key(x, y, z);
                        int[] was = cells.get(key);
                        boolean wall = was != null && (was[3] == Role.GLASS.ordinal() || was[3] == Role.FRAME.ordinal());
                        if (d == radius && (post || y == h + 5)) {
                            put(x, y, z, Role.FRAME, style.base.pick(0.5), 0.6 + 0.02 * (y - surface[i]));
                        } else if (wall && !post && y <= h + 4) {
                            cells.remove(key);
                        }
                    }
                    if (d == radius && post) {
                        put(x, h + 6, z, Role.LIGHT, style.lights.pick(0.1), 0.74);
                        taken[i] = true;
                    }
                }
            }
            int m = column(s[0] * radius, s[1] * radius);
            doors.add(new int[]{s[0] * radius, surface[m] + 1, s[1] * radius});
            for (int d = (int) treeRadius - 1; d <= reach; d++) {
                double bend = Math.sin(d * 0.35 + noise.white(s[0], 3, s[1]) * 6) * 1.6 * Math.max(0, Math.min(1, (radius - 4 - d) / 5.0));
                for (int w = -1; w <= 1; w++) {
                    int o = w + (int) Math.round(bend);
                    int x = s[0] * d + s[1] * o;
                    int z = s[1] * d + s[0] * o;
                    if (inside(x, z)) {
                        path[column(x, z)] = true;
                    }
                }
            }
        }
        return doors;
    }

    // ---- the tree --------------------------------------------------------------------

    private void tree() {
        int foot = surface[column(0, 0)];
        if (foot == Land.NO_GROUND) {
            foot = 0;
        }
        int bare = Math.max(3, style.tree / 6);
        top = foot + style.tree + 2;
        int layers = Math.max(3, style.tree / 4);
        double wide = treeRadius / (1 - 0.5 / layers);
        for (int y = 1; y <= style.tree; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    boolean middle = dx == 0 && dz == 0;
                    if (middle && y < style.tree - 1 || !middle && y < style.tree * 0.7 && (dx == 0 || dz == 0) || y <= 1) {
                        put(dx, foot + y, dz, Role.TRUNK, style.trunk.pick(roll(dx, y, dz)), 0.42 + 0.2 * y / style.tree);
                        taken[column(dx, dz)] = true;
                    }
                }
            }
        }
        int box = (int) Math.ceil(treeRadius) + 1;
        for (int y = bare; y <= style.tree; y++) {
            double t = (y - bare) / (double) Math.max(1, style.tree - bare);
            double at = t * layers;
            double tier = at - Math.floor(at); // 0 at the wide lower edge of a tier
            double r = y == style.tree ? 0.6 : Math.max(0.9, wide * (1 - (Math.floor(at) + tier * 0.55) / (layers + 0.35)) * (1.06 - 0.42 * tier));
            for (int dx = -box; dx <= box; dx++) {
                for (int dz = -box; dz <= box; dz++) {
                    double d = Math.hypot(dx, dz);
                    double ragged = r + (noise.white(dx, y, dz) - 0.55) * 0.9 * Math.min(1, r / 3);
                    if (d > ragged || cells.containsKey(key(dx, foot + y, dz))) {
                        continue;
                    }
                    double when = 0.46 + 0.2 * y / style.tree;
                    double angle = Math.atan2(dz, dx) / Math.PI / 2;
                    double turns = angle * 2 + y * 0.24;
                    boolean skin = d > ragged - 1.15;
                    if (skin && r > 1.4 && Math.abs(turns - Math.round(turns)) * r * 3.14 < 0.62) {
                        put(dx, foot + y, dz, Role.LIGHT, style.lights.pick(noise.white(dx, y + 7, dz)), when + 0.12);
                    } else if (skin && tier < 0.35 && noise.white(dx, y + 3, dz) < 0.13) {
                        put(dx, foot + y, dz, Role.BALL, style.balls.pick(noise.white(dx, y + 9, dz)), when + 0.12);
                    } else {
                        put(dx, foot + y, dz, Role.LEAVES, style.leaves.pick(noise.white(dx, y + 5, dz)), when);
                    }
                }
            }
        }
        for (int dx = -box; dx <= box; dx++) { // snow lies where the sky sees a branch
            for (int dz = -box; dz <= box; dz++) {
                for (int y = foot + style.tree; y > foot; y--) {
                    int[] c = cells.get(key(dx, y, dz));
                    if (c != null) {
                        if (c[3] == Role.LEAVES.ordinal() && noise.white(dx, 77, dz) < 0.62) {
                            put(dx, y + 1, dz, Role.SNOW, noise.white(dx, 78, dz) < 0.3 ? "SNOW[layers=2]" : "SNOW", 0.7);
                        }
                        break;
                    }
                }
            }
        }
        int arm = style.tree >= 16 ? 2 : 1;
        for (int k = -arm; k <= arm; k++) {
            for (int[] at : new int[][]{{0, k, 0}, {k, 0, 0}, {0, 0, k}}) {
                put(at[0], top + at[1], at[2], Role.STAR, style.star.pick(0.5), 0.72);
            }
        }
        for (int[] s : new int[][]{{1, 1}, {1, -1}, {-1, 1}, {-1, -1}}) {
            if (arm > 1) {
                put(s[0], top, s[1], Role.STAR, style.star.pick(0.5), 0.72);
            }
        }
        top += arm;
    }

    // ---- where one can go ------------------------------------------------------------

    /** The two blocks over the floor are free: nothing of ours, no rock, no chest of somebody. */
    private boolean room(int dx, int dz) {
        int i = column(dx, dz);
        if (surface[i] == Land.NO_GROUND || taken[i]) {
            return false;
        }
        for (int y = surface[i] + 1; y <= surface[i] + 2; y++) {
            int[] c = cells.get(key(dx, y, dz));
            if (c != null && c[3] != Role.SNOW.ordinal() || land.at(dx, y, dz) == Land.Kind.SOLID || land.at(dx, y, dz) == Land.Kind.KEEP) {
                return false;
            }
        }
        return true;
    }

    private void reach() {
        open = new boolean[surface.length];
        List<int[]> queue = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) >= 2 && room(dx, dz)) {
                    open[column(dx, dz)] = true;
                    queue.add(new int[]{dx, dz});
                }
            }
        }
        for (int k = 0; k < queue.size(); k++) {
            int[] c = queue.get(k);
            for (int[] s : SIDES) {
                int x = c[0] + s[0];
                int z = c[1] + s[1];
                if (inside(x, z) && !open[column(x, z)] && room(x, z) && Math.abs(surface[column(x, z)] - surface[column(c[0], c[1])]) <= 1) {
                    open[column(x, z)] = true;
                    queue.add(new int[]{x, z});
                }
            }
        }
    }

    // ---- things on the hill ----------------------------------------------------------

    /** Every column of the disc is open floor under the dome, no path, and differs from the middle by at most so much. */
    private boolean free(int cx, int cz, double r, int steps) {
        int box = (int) Math.ceil(r);
        if (Math.hypot(cx, cz) + r > radius - 2 || !open[column(cx, cz)]) {
            return false;
        }
        for (int dx = -box; dx <= box; dx++) {
            for (int dz = -box; dz <= box; dz++) {
                if (Math.hypot(dx, dz) <= r + 0.3) {
                    int i = column(cx + dx, cz + dz);
                    if (!open[i] || path[i] || clear[i] || Math.abs(surface[i] - surface[column(cx, cz)]) > steps) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** A box of three blocks each way stands beside the tree, on a floor of its own. Null when there is no room. */
    private int[] bigPresent() {
        int[] at = bigPresent(2.9, 2);
        at = at != null ? at : bigPresent(2.3, 4); // a terrace on a steep hill
        return at != null ? at : bigPresent(1.5, 6);
    }

    private int[] bigPresent(double room, int steps) {
        for (double far = treeRadius + 3; far < radius - 5; far += 1) {
            for (int k = 0; k < 28; k++) { // between two paths first
                double angle = Math.PI / 4 + Math.PI / 2 * (k + (int) (noise.white(1, 2, 3) * 4)) + (k / 4 + 1) / 2 * (k / 4 % 2 == 0 ? 0.2 : -0.2);
                int cx = (int) Math.round(Math.cos(angle) * far);
                int cz = (int) Math.round(Math.sin(angle) * far);
                if (!free(cx, cz, room, steps)) {
                    continue;
                }
                int y = Integer.MIN_VALUE;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        y = Math.max(y, surface[column(cx + dx, cz + dz)]);
                    }
                }
                boolean step = false;
                for (int n = -1; n <= 1; n++) {
                    for (int[] s : SIDES) {
                        int i = column(cx + 2 * s[0] + n * s[1], cz + 2 * s[1] + n * s[0]);
                        step |= open[i] && Math.abs(surface[i] - y) <= 1;
                    }
                }
                if (!step) {
                    continue;
                }
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int i = column(cx + dx, cz + dz);
                        surface[i] = y;
                        taken[i] = true;
                        for (int up = 1; up <= 4; up++) {
                            put(cx + dx, y + up, cz + dz, Role.GIFT, "AIR", 0.05);
                        }
                    }
                }
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        clear[column(cx + dx, cz + dz)] = true;
                    }
                }
                return new int[]{cx, y + 1, cz};
            }
        }
        return null;
    }

    private void decor(List<int[]> doors) {
        for (int[] d : doors) { // candy canes on both sides of the way in
            int sx = Integer.signum(d[0]);
            int sz = Integer.signum(d[2]);
            for (int w : new int[]{-3, 3}) {
                int x = sx * (radius - 5) + sz * w;
                int z = sz * (radius - 5) + sx * w;
                int i = column(x, z);
                if (open[i] && !path[i] && !clear[i]) {
                    cane(x, z, -sx, -sz);
                }
            }
        }
        double hill = style.radius * style.radius;
        double many = style.decor * (hill + 0.5 * (radius * radius - hill)) / 676.0; // the even snow is for walking and fighting
        scatter((int) Math.round(9 * many), 1, 1.6, 2, this::spruce);
        scatter((int) Math.round(6 * many), 2, 2.2, 2, this::rock);
        scatter((int) Math.round(3 * many), 3, 1.2, 1, this::snowman);
        scatter((int) Math.round(8 * many), 4, 1.0, 1, this::lantern);
        scatter((int) Math.round(3 * many), 5, 1.4, 1, (x, z) -> cane(x, z, 1, 0));
    }

    private interface Thing {
        void at(int x, int z);
    }

    private void scatter(int wanted, int kind, double room, int steps, Thing thing) {
        for (int n = 0; n < wanted * 12 && wanted > 0; n++) {
            double angle = noise.white(n, kind, 50) * Math.PI * 2;
            double d = treeRadius + 2 + (radius - treeRadius - 5) * noise.white(n, kind, 51);
            int x = (int) Math.round(Math.cos(angle) * d);
            int z = (int) Math.round(Math.sin(angle) * d);
            if (free(x, z, room, steps)) {
                thing.at(x, z);
                reach();
                wanted--;
            }
        }
    }

    private void cane(int x, int z, int sx, int sz) {
        int y = surface[column(x, z)];
        int[][] at = {{0, 1, 0}, {0, 2, 0}, {0, 3, 0}, {0, 4, 0}, {sx, 5, sz}, {sx * 2, 4, sz * 2}};
        for (int k = 0; k < at.length; k++) {
            List<String> two = style.sweet.names();
            put(x + at[k][0], y + at[k][1], z + at[k][2], Role.DECOR, two.get(k % two.size()), 0.66 + 0.01 * k);
        }
        put(x, y + 5, z, Role.DECOR, style.sweet.names().get(0), 0.7);
        taken[column(x, z)] = true;
    }

    private void spruce(int x, int z) {
        int y = surface[column(x, z)];
        int high = 4 + (int) (noise.white(x, 60, z) * 4);
        for (int k = 1; k <= high; k++) {
            put(x, y + k, z, k < high ? Role.TRUNK : Role.LEAVES, k < high ? style.trunk.pick(0.5) : style.leaves.pick(0.5), 0.5 + 0.02 * k);
            int wide = k < 2 || k == high ? 0 : (high - k) % 2 == 0 ? 2 : 1;
            for (int dx = -wide; dx <= wide; dx++) {
                for (int dz = -wide; dz <= wide; dz++) {
                    int d = Math.abs(dx) + Math.abs(dz);
                    if (d > 0 && d <= wide && y + k > surface[column(x + dx, z + dz)] + 1) {
                        put(x + dx, y + k, z + dz, Role.LEAVES, style.leaves.pick(roll(x + dx, k, z + dz)), 0.52 + 0.02 * k);
                        if (d == wide && !cells.containsKey(key(x + dx, y + k + 1, z + dz))) {
                            put(x + dx, y + k + 1, z + dz, Role.SNOW, "SNOW", 0.68);
                        }
                    }
                }
            }
        }
        put(x, y + high + 1, z, Role.SNOW, "SNOW", 0.68);
        for (int[] s : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) { // the lower branches hang over these
            int i = column(x + s[0], z + s[1]);
            taken[i] = true;
        }
    }

    private void rock(int x, int z) {
        double r = 1.2 + noise.white(x, 61, z);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int h = (int) Math.round((1 - Math.hypot(dx, dz) / (r + 0.4)) * 2.8 + noise.white(dx, 62, dz) * 0.5);
                int i = column(x + dx, z + dz);
                for (int k = 1; k <= h; k++) {
                    put(x + dx, surface[i] + k, z + dz, Role.DECOR, noise.white(x + dx, k, z + dz) < 0.5 ? "STONE" : noise.white(x + dx, k, z + dz) < 0.8 ? "COBBLESTONE" : "ANDESITE", 0.45);
                }
                if (h > 0) {
                    put(x + dx, surface[i] + h + 1, z + dz, Role.SNOW, "SNOW", 0.68);
                    taken[i] = true;
                }
            }
        }
    }

    private void snowman(int x, int z) {
        int y = surface[column(x, z)];
        put(x, y + 1, z, Role.DECOR, "SNOW_BLOCK", 0.6);
        put(x, y + 2, z, Role.DECOR, "WHITE_CONCRETE", 0.62); // two of snow under a pumpkin would come alive
        put(x, y + 3, z, Role.DECOR, "CARVED_PUMPKIN", 0.64);
        taken[column(x, z)] = true;
    }

    private void lantern(int x, int z) {
        int y = surface[column(x, z)];
        put(x, y + 1, z, Role.DECOR, "SPRUCE_FENCE", 0.6);
        put(x, y + 2, z, Role.DECOR, "SPRUCE_FENCE", 0.62);
        put(x, y + 3, z, Role.DECOR, "LANTERN", 0.64);
        taken[column(x, z)] = true;
    }

    // ---- presents --------------------------------------------------------------------

    /** Far from each other, on floor that can be reached. The big one comes first when there is room for it. */
    private List<int[]> spots(int[] big, List<int[]> doors) {
        List<int[]> spots = new ArrayList<>();
        if (big != null) {
            spots.add(big);
        }
        List<int[]> all = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > treeRadius * 0.6 && d < radius - 3 && open[column(dx, dz)] && !path[column(dx, dz)]) {
                    all.add(new int[]{dx, surface[column(dx, dz)] + 1, dz});
                }
            }
        }
        all.sort(Comparator.comparingDouble(c -> noise.white(c[0], 70, c[2])));
        for (int apart = 4; apart >= 2 && spots.size() <= style.presents; apart--) {
            for (int[] c : all) {
                if (spots.size() > style.presents) {
                    break;
                }
                boolean alone = true;
                for (int[] s : spots) {
                    alone &= Math.hypot(c[0] - s[0], c[2] - s[2]) >= (s == big ? apart + 1.5 : apart);
                }
                if (alone && land.at(c[0], c[1], c[2]) != Land.Kind.SOLID) {
                    spots.add(c);
                }
            }
        }
        for (int[] s : spots) {
            if (s != big) {
                put(s[0], s[1], s[2], Role.GIFT, "AIR", 0.05);
            }
        }
        return spots;
    }

    // ---- the ground ------------------------------------------------------------------

    private void fill() {
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int i = column(dx, dz);
                int g = ground[i];
                if (g == Land.NO_GROUND) {
                    continue;
                }
                int s = surface[i];
                double d = Math.hypot(dx, dz);
                boolean in = under(dx, dz);
                double edge = (d - radius) / Math.max(1, style.foot);
                boolean snowed = in || s > g || path[i] || edge < 1 && 1 - edge + 0.3 * noise.fractal(dx / 3.0, dz / 3.0) > 0.15 + 0.6 * noise.white(dx, 21, dz);
                if (!snowed) {
                    continue;
                }
                for (int y = g; y <= s; y++) {
                    if (y == g && (land.at(dx, y, dz) != Land.Kind.SOLID || keepNear(dx, y, dz) || s > g + 1)) {
                        continue;
                    }
                    Role role = y == s ? path[i] ? Role.PATH : Role.HIGH : Role.CORE;
                    double when = 0.03 + 0.4 * Math.max(0, Math.min(1, 1 - (s - y + noise.white(dx, 41, dz) * 0.9) / (style.hill + 3.0)));
                    Mix mix = role == Role.PATH ? style.path : role == Role.HIGH ? style.snow : style.core;
                    if (y == g) {
                        cell(dx, y, dz, role, mix.pick(roll(dx, y, dz)), when);
                    } else {
                        put(dx, y, dz, role, mix.pick(roll(dx, y, dz)), when);
                    }
                }
                int up = Math.min(land.top(dx, dz), s + 60);
                for (int y = s + 1; y <= up; y++) {
                    if (land.at(dx, y, dz) == Land.Kind.PLANT && !keepNear(dx, y, dz) && !cells.containsKey(key(dx, y, dz))) {
                        cell(dx, y, dz, Role.CLEAR, "AIR", 0.02 + 0.2 * Math.min(1, d / reach) * noise.white(dx, y, dz));
                    }
                }
            }
        }
    }

    private boolean kept(int dx, int dy, int dz) {
        return inside(dx, dz) && land.at(dx, dy, dz) == Land.Kind.KEEP;
    }

    private boolean keepNear(int dx, int dy, int dz) {
        return kept(dx, dy, dz) || kept(dx, dy + 1, dz) || kept(dx, dy - 1, dz) || kept(dx + 1, dy, dz) || kept(dx - 1, dy, dz)
                || kept(dx, dy, dz + 1) || kept(dx, dy, dz - 1);
    }

    private double roll(int dx, int y, int dz) {
        return Math.min(0.999999, 0.5 * noise.smooth(dx / 2.7, y / 2.2, dz / 2.7) + 0.5 * noise.white(dx, y, dz));
    }

    private static long key(int x, int y, int z) {
        return (x + 512L) << 40 | (y + 512L) << 20 | (z + 512L);
    }

    /** Over the ground only, and never where something of the land stays. A later block takes the place of an earlier one. */
    private void put(int dx, int y, int dz, Role role, String block, double when) {
        if (inside(dx, dz) && ground[column(dx, dz)] != Land.NO_GROUND && y > ground[column(dx, dz)]
                && land.at(dx, y, dz) != Land.Kind.KEEP && land.at(dx, y, dz) != Land.Kind.SOLID) {
            cell(dx, y, dz, role, block, when);
        }
    }

    private void cell(int dx, int y, int dz, Role role, String block, double when) {
        int b = index.computeIfAbsent(block, k -> {
            palette.add(k);
            return palette.size() - 1;
        });
        cells.put(key(dx, y, dz), new int[]{dx, y, dz, role.ordinal(), (int) (Math.max(0, Math.min(1, when)) * 1e6), b});
    }
}
