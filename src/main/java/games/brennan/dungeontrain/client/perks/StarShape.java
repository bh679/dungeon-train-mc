package games.brennan.dungeontrain.client.perks;

import java.util.Arrays;

/**
 * A five-pointed star, the shape a perk's full fifty takes beside its moons ({@code PerkRing}), in the
 * perks menu and on the in-world Engine Star alike. Pure geometry with y pointing up and one point at the
 * top, so either renderer can map it into its own space.
 */
public final class StarShape {

    public static final int POINTS = 5;
    /** Inner radius against the outer. */
    public static final double INNER = 0.45;

    private StarShape() {}

    /** The ten corners as {@code x0, y0, x1, y1, ...}, outer first at the top, going clockwise. */
    public static double[] vertices(double r) {
        double[] v = new double[POINTS * 4];
        for (int i = 0; i < POINTS * 2; i++) {
            double a = Math.PI / 2 - i * Math.PI / POINTS;
            double rr = i % 2 == 0 ? r : r * INNER;
            v[i * 2] = Math.cos(a) * rr;
            v[i * 2 + 1] = Math.sin(a) * rr;
        }
        return v;
    }

    /** The lowest y the star reaches (its two bottom points). */
    public static double bottom(double r) {
        return -r * Math.cos(Math.PI / POINTS);
    }

    /** Where the horizontal line at {@code y} is inside the star: x pairs {@code [in, out, in, out...]}. */
    public static double[] spans(double[] v, double y) {
        int n = v.length / 2;
        double[] xs = new double[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            double x1 = v[i * 2], y1 = v[i * 2 + 1];
            double x2 = v[(i + 1) % n * 2], y2 = v[(i + 1) % n * 2 + 1];
            if (y1 <= y && y < y2 || y2 <= y && y < y1) xs[count++] = x1 + (y - y1) * (x2 - x1) / (y2 - y1);
        }
        double[] out = Arrays.copyOf(xs, count - count % 2);
        Arrays.sort(out);
        return out;
    }
}
