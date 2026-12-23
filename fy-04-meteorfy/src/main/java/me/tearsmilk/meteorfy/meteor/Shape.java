package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Geometry of the boulder and the bowl under it. */
public final class Shape {

    /** The bowl is this much wider than the boulder. */
    private static final int RIM = 2;
    /** Free blocks of the protected zone around the bowl. */
    public static final int MARGIN = 2;
    /** Everything this far above the ground is cleared from the bowl. */
    public static final int CLEAR = 6;

    private Shape() {}

    public static int bowlRadius(MeteorType t) {
        return t.size + RIM;
    }

    public static int depth(MeteorType t) {
        return t.size >= 4 ? 3 : t.size == 1 ? 1 : 2;
    }

    /** Height of the boulder centre above the ground block. */
    public static int center(MeteorType t) {
        return t.size - depth(t);
    }

    public static int bottom(MeteorType t) {
        return -depth(t) - 1;
    }

    public static int top(MeteorType t) {
        return Math.max(CLEAR, center(t) + t.size + 1);
    }

    private static double outer(MeteorType t) {
        return (t.size + 0.3) * (t.size + 0.3);
    }

    private static double inner(MeteorType t) {
        return (t.size * 0.5 + 0.3) * (t.size * 0.5 + 0.3);
    }

    /** What one whole meteorite pays on average, in the given currency. */
    public static double expectedMoney(MeteorType t, String currency) {
        int core = 0;
        int shell = 0;
        for (int dx = -t.size; dx <= t.size; dx++) {
            for (int dy = -t.size; dy <= t.size; dy++) {
                for (int dz = -t.size; dz <= t.size; dz++) {
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d <= inner(t)) {
                        core++;
                    } else if (d <= outer(t)) {
                        shell++;
                    }
                }
            }
        }
        double veins = shell * t.veins / 100;
        return (core + veins) * t.coreLoot.expectedMoney(currency) + (shell - veins) * t.shellLoot.expectedMoney(currency);
    }

    /** @param x,y,z the ground block in the middle */
    public static List<Cell> cells(MeteorType t, int x, int y, int z, Random random) {
        String air = Material.AIR.createBlockData().getAsString();
        List<Cell> out = new ArrayList<>();
        int bowl = bowlRadius(t);
        int cy = center(t);
        double outer = outer(t);
        double inner = inner(t);
        for (int dx = -bowl; dx <= bowl; dx++) {
            for (int dz = -bowl; dz <= bowl; dz++) {
                double flat = dx * dx + dz * dz;
                boolean inBowl = flat <= (bowl + 0.3) * (bowl + 0.3);
                int floor = (int) -Math.round(depth(t) * (1 - flat / (double) (bowl * bowl)));
                for (int dy = bottom(t); dy <= top(t); dy++) {
                    double d = flat + (dy - cy) * (dy - cy);
                    if (d <= outer) {
                        boolean core = d <= inner || random.nextDouble() * 100 < t.veins;
                        Material m = (core ? t.core : t.shell).pick(random);
                        out.add(new Cell(x + dx, y + dy, z + dz, m.createBlockData().getAsString(), core ? Cell.Kind.CORE : Cell.Kind.SHELL));
                    } else if (inBowl && dy > floor) {
                        out.add(new Cell(x + dx, y + dy, z + dz, air, Cell.Kind.AIR));
                    } else if (inBowl && dy == floor && !t.crater.isEmpty() && random.nextInt(100) < 75) {
                        out.add(new Cell(x + dx, y + dy, z + dz, t.crater.pick(random).createBlockData().getAsString(), Cell.Kind.CRATER));
                    }
                }
            }
        }
        return out;
    }
}
