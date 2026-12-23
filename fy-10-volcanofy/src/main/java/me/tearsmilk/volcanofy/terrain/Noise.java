package me.tearsmilk.volcanofy.terrain;

/** Smooth seeded noise without any state besides the seed. */
final class Noise {

    private final long seed;

    Noise(long seed) {
        this.seed = seed;
    }

    /** 0..1, the same for the same place. */
    double white(int x, int y, int z) {
        long h = seed + x * 0x9E3779B97F4A7C15L + y * 0xC2B2AE3D27D4EB4FL + z * 0x165667B19E3779F9L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 11) * 0x1.0p-53;
    }

    private static double ease(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private static double mix(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /** One octave, 0..1. */
    double smooth(double x, double y, double z) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = ease(x - ix);
        double fy = ease(y - iy);
        double fz = ease(z - iz);
        double a = mix(mix(white(ix, iy, iz), white(ix + 1, iy, iz), fx), mix(white(ix, iy, iz + 1), white(ix + 1, iy, iz + 1), fx), fz);
        double b = mix(mix(white(ix, iy + 1, iz), white(ix + 1, iy + 1, iz), fx),
                mix(white(ix, iy + 1, iz + 1), white(ix + 1, iy + 1, iz + 1), fx), fz);
        return mix(a, b, fy);
    }

    /** Three octaves, about -1..1. */
    double fractal(double x, double z) {
        double v = smooth(x, 0.5, z) * 4 + smooth(x * 2.03 + 17, 7.5, z * 2.03 - 5) * 2 + smooth(x * 4.1 - 31, 13.5, z * 4.1 + 11);
        return v / 3.5 - 1;
    }
}
