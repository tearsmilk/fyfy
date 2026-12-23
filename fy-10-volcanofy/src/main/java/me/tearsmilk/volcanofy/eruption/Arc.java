package me.tearsmilk.volcanofy.eruption;

/**
 * The flight of something thrown out of the crater, known to the tick before it starts. Dropped items and
 * falling blocks move by the same rule in every version: each tick the fall speed grows by 0.04, the thing
 * moves, then all three speeds shrink by 2 percent. The way after n ticks is therefore speed * grip(n) + drop(n),
 * which can be solved for the speed. Nobody has to move the thing by hand, and clients draw it smoothly.
 */
public final class Arc {

    static final double GRAVITY = 0.04;
    static final double DRAG = 0.98;
    /** The game cuts every part of a speed above this when it tells the players about it. */
    static final double FASTEST = 3.7;

    public final double x;
    public final double y;
    public final double z;
    /** Speed at the start, blocks per tick. */
    public final double vx;
    public final double vy;
    public final double vz;
    public final int ticks;

    private Arc(double x, double y, double z, double vx, double vy, double vz, int ticks) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
        this.ticks = ticks;
    }

    /** How far a speed of 1 carries in n ticks. */
    static double grip(int n) {
        return (1 - Math.pow(DRAG, n)) / (1 - DRAG);
    }

    /** How far the weight alone pulls down in n ticks (negative). */
    static double drop(int n) {
        // tick k moves it by -GRAVITY * (1 + DRAG + ... + DRAG^(k-1))
        return -GRAVITY / (1 - DRAG) * (n - DRAG * grip(n));
    }

    /**
     * @param rise how many blocks above the start the highest point should be; more when the target is higher or too far
     */
    public static Arc between(double x, double y, double z, double tx, double ty, double tz, double rise) {
        double top = Math.max(rise, ty - y + 1.5);
        for (; ; top += 2) {
            int up = 1;
            while (up < 400 && height(up) < top) {
                up++;
            }
            int n = up;
            double start = -(drop(up) - drop(up - 1)) / Math.pow(DRAG, up - 1); // no fall speed is left at the top
            while (n < 1200 && start * grip(n) + drop(n) > ty - y) {
                n++;
            }
            double g = grip(n);
            double vx = (tx - x) / g;
            double vz = (tz - z) / g;
            double vy = (ty - y - drop(n)) / g;
            if (Math.abs(vx) <= FASTEST && Math.abs(vz) <= FASTEST && vy <= FASTEST || top > 150) {
                return new Arc(x, y, z, vx, vy, vz, n);
            }
        }
    }

    /** The highest point of a throw that rises for n ticks. */
    private static double height(int n) {
        double start = -(drop(n) - drop(n - 1)) / Math.pow(DRAG, n - 1);
        return start * grip(n) + drop(n);
    }

    public double x(int tick) {
        return x + vx * grip(tick);
    }

    public double y(int tick) {
        return y + vy * grip(tick) + drop(tick);
    }

    public double z(int tick) {
        return z + vz * grip(tick);
    }
}
