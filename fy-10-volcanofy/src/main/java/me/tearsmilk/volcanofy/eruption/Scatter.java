package me.tearsmilk.volcanofy.eruption;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Where the things of one wave fly: every side of the mountain and every distance gets its share, so no
 * place around it is better than another. Patterns differ in the order and the rhythm only.
 */
public final class Scatter {

    public enum Pattern {
        /** All sides in a mixed order. */
        BURST,
        /** All sides at once. */
        RING,
        /** Side after side, like a sprinkler. */
        SPIRAL,
        /** Several jets, each in one direction, one jet after another. */
        JETS,
        /** One half, a pause, the other half. */
        HALVES;

        public static Pattern of(String name) {
            try {
                return valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** One throw. */
    public static final class Aim {
        /** Radians. */
        public final double angle;
        /** 0 is the inner edge of the ring, 1 the outer one. */
        public final double far;
        /** Ticks after the beginning of the wave. */
        public final int delay;

        Aim(double angle, double far, int delay) {
            this.angle = angle;
            this.far = far;
            this.delay = delay;
        }
    }

    private Scatter() {}

    /** @param length how many ticks the throws of the wave may take */
    public static List<Aim> wave(Pattern pattern, int count, int length, Random random) {
        double turn = random.nextDouble() * Math.PI * 2;
        List<Integer> rings = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rings.add(i);
        }
        java.util.Collections.shuffle(rings, random);
        List<double[]> sides = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double angle = turn + Math.PI * 2 * (i + random.nextDouble() * 0.8 + 0.1) / count;
            // equal shares of the area, not of the radius: the outer part of a ring is larger
            sides.add(new double[] {angle, (rings.get(i) + random.nextDouble()) / count});
        }
        int[] delay = new int[count];
        int span = Math.max(1, length);
        List<Integer> mixed = new ArrayList<>(rings);
        java.util.Collections.shuffle(mixed, random);
        for (int i = 0; i < count; i++) {
            switch (pattern) {
                case RING:
                    delay[i] = i % 3;
                    break;
                case SPIRAL:
                    delay[i] = span * i / count;
                    break;
                case JETS: {
                    int jets = Math.max(1, Math.min(6, (count + 2) / 3));
                    int jet = i * jets / count;
                    delay[i] = span * jet / jets + i % 3;
                    break;
                }
                case HALVES:
                    delay[i] = i * 2 < count ? i % 5 : span / 2 + i % 5;
                    break;
                default:
                    delay[i] = span * mixed.get(i) / count;
            }
        }
        List<Aim> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new Aim(sides.get(i)[0], sides.get(i)[1], Math.min(delay[i], span)));
        }
        out.sort((a, b) -> Integer.compare(a.delay, b.delay));
        return out;
    }

    /** The distance from the middle for {@link Aim#far}, so that every square metre between the two circles gets the same. */
    public static double distance(double from, double to, double far) {
        return Math.sqrt(from * from + (to * to - from * from) * far);
    }

    /** How many things one eruption throws out. */
    public static int amount(double base, double perPlayer, int players, int max) {
        return (int) Math.max(0, Math.min(max, Math.round(base + perPlayer * players)));
    }

    /** Share a number between the waves: no wave differs from another by more than one. */
    public static int share(int total, int waves, int wave) {
        return total * (wave + 1) / waves - total * wave / waves;
    }
}
