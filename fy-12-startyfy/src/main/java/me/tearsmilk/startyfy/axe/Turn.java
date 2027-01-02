package me.tearsmilk.startyfy.axe;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A turn around the vertical axis or a mirror image: for places and for what a block state says about directions.
 * Coordinates of the game: x+ is east, z+ is south; a quarter clockwise (seen from above) makes east out of north.
 */
public final class Turn {

    private static final String[] AROUND = {"north", "east", "south", "west"};

    /** 0..3 quarters clockwise, then the mirrors. */
    public static final Turn NONE = new Turn(0, false, false, false);

    private final int quarters;
    private final boolean x;
    private final boolean y;
    private final boolean z;
    private final Map<State, State> known = new ConcurrentHashMap<>();

    private Turn(int quarters, boolean x, boolean y, boolean z) {
        this.quarters = quarters;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static Turn quarters(int n) {
        return new Turn((n % 4 + 4) % 4, false, false, false);
    }

    /** Mirror so that this axis changes its sign: 'x' swaps east and west, 'y' up and down, 'z' north and south. */
    public static Turn mirror(char axis) {
        return new Turn(0, axis == 'x', axis == 'y', axis == 'z');
    }

    public int turnX(int px, int pz) {
        switch (quarters) {
            case 1: return -pz;
            case 2: return -px;
            case 3: return pz;
            default: return x ? -px : px;
        }
    }

    public int turnY(int py) {
        return y ? -py : py;
    }

    public int turnZ(int px, int pz) {
        switch (quarters) {
            case 1: return px;
            case 2: return -pz;
            case 3: return -px;
            default: return z ? -pz : pz;
        }
    }

    /** north -> east for one quarter; words that are no direction stay. */
    private String way(String way) {
        if (y && way.equals("up")) {
            return "down";
        }
        if (y && way.equals("down")) {
            return "up";
        }
        for (int i = 0; i < 4; i++) {
            if (AROUND[i].equals(way)) {
                if (z && i % 2 == 0 || x && i % 2 == 1) {
                    return AROUND[(i + 2) % 4];
                }
                return AROUND[(i + quarters) % 4];
            }
        }
        return way;
    }

    public State turn(State s) {
        if (s.properties().isEmpty()) {
            return s;
        }
        State t = known.get(s);
        if (t == null) {
            t = work(s);
            known.put(s, t);
        }
        return t;
    }

    private State work(State s) {
        Map<String, String> old = s.properties();
        Map<String, String> now = new HashMap<>(old);
        boolean flat = x || z; // a mirror of the plan swaps left and right
        for (Map.Entry<String, String> e : old.entrySet()) {
            String key = e.getKey();
            String value = e.getValue();
            switch (key) {
                case "facing":
                case "vertical_direction":
                case "horizontal_facing":
                    now.put(key, way(value));
                    break;
                case "axis":
                    if (quarters % 2 == 1 && !value.equals("y")) {
                        now.put(key, value.equals("x") ? "z" : value.equals("z") ? "x" : value);
                    }
                    break;
                case "north":
                case "east":
                case "south":
                case "west":
                    now.put(way(key), value); // fences, panes, vines, redstone, walls, mushrooms, fire
                    break;
                case "up":
                case "down":
                    if (y && old.containsKey("up") && old.containsKey("down")) {
                        now.put(way(key), value);
                    }
                    break;
                case "rotation": // signs, banners, heads: 16 steps clockwise, 0 = south
                    try {
                        int r = Integer.parseInt(value);
                        now.put(key, String.valueOf(((x ? -r : z ? 8 - r : r + quarters * 4) % 16 + 16) % 16));
                    } catch (NumberFormatException ignored) {
                        // not the rotation of a sign
                    }
                    break;
                case "shape":
                    now.put(key, shape(value, flat, s.type.endsWith("_stairs")));
                    break;
                case "orientation": { // jigsaw, crafter: "north_up", "up_east"
                    String[] two = value.split("_");
                    if (two.length == 2) {
                        String front = way(two[0]);
                        String top = way(two[1]);
                        now.put(key, front + "_" + (isUp(front) || top.equals("up") ? top : "up"));
                    }
                    break;
                }
                case "hinge":
                    if (flat) {
                        now.put(key, value.equals("left") ? "right" : "left");
                    }
                    break;
                case "type": // the halves of a double chest; slabs say top, bottom, double
                    if (flat && (value.equals("left") || value.equals("right"))) {
                        now.put(key, value.equals("left") ? "right" : "left");
                    } else if (y) {
                        now.put(key, half(value));
                    }
                    break;
                case "half":
                case "face":
                case "attachment":
                    if (y) {
                        now.put(key, half(value));
                    }
                    break;
                case "hanging":
                    if (y && (s.type.endsWith("lantern"))) {
                        now.put(key, value.equals("true") ? "false" : "true");
                    }
                    break;
                default:
                    if (key.endsWith("_facing") || key.endsWith("_direction")) {
                        now.put(key, way(value));
                    }
            }
        }
        return s.with(now);
    }

    private static boolean isUp(String way) {
        return way.equals("up") || way.equals("down");
    }

    private static String half(String v) {
        switch (v) {
            case "top": return "bottom";
            case "bottom": return "top";
            case "upper": return "lower";
            case "lower": return "upper";
            case "floor": return "ceiling";
            case "ceiling": return "floor";
            default: return v;
        }
    }

    private String shape(String v, boolean flat, boolean stairs) {
        if (stairs) { // straight, inner_left ... : relative to the block itself
            return !flat ? v : v.endsWith("left") ? v.replace("left", "right") : v.replace("right", "left");
        }
        if (v.startsWith("ascending_")) {
            return "ascending_" + way(v.substring(10));
        }
        String[] two = v.split("_");
        if (two.length != 2) {
            return v;
        }
        String a = way(two[0]);
        String b = way(two[1]);
        if (a.equals(two[0]) && b.equals(two[1])) {
            return v;
        }
        // rails are named north_south, east_west, south_east, south_west, north_west, north_east
        if (a.equals("east") && b.equals("west") || a.equals("west") && b.equals("east")) {
            return "east_west";
        }
        return a.equals("north") || a.equals("south") && !b.equals("north") ? a + "_" + b : b + "_" + a;
    }
}
