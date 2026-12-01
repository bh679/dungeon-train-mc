package games.brennan.dungeontrain.client.constellation;

import java.util.Arrays;

/**
 * The tear's line and spark spots for one night grid ({@link ConstellationCrack#sparks}), worked out once
 * and kept while the grid stays the same: where each spot sits, how likely it is to light, and which way
 * it travels. Only the rolls that change with time ({@link #roll}) are done each frame, so the sparks
 * come out exactly as {@link ConstellationCrack#sparks} has always made them, with no per-frame garbage.
 *
 * <p>Render thread only. There is one instance, rebuilt in place (its arrays reused) when the grid
 * changes, so it holds the latest grid's spots only: a frame's draw must roll it before the next frame's
 * work-out.</p>
 */
final class ConstellationTearSpots {

    /** Takes one spark, {@code (x, y)} in radii at {@code alpha}. */
    interface Sink {
        void spark(float x, float y, float alpha);
    }

    private static final ConstellationTearSpots SHARED = new ConstellationTearSpots();

    private boolean[][] night;
    private int n, seed, count, lineLength, builds;
    private float cell;
    private int[] fi = new int[0], fj = new int[0];
    private float[] x = new float[0], y = new float[0], keep = new float[0], outX = new float[0], outY = new float[0];
    private double[] beatPhase = new double[0], tripPhase = new double[0];
    private float[] line = new float[0];
    private final float[] near = new float[2];

    private ConstellationTearSpots() {}

    /**
     * The spots for {@code night}, worked out again only when the grid, cell size or seed differ from the
     * last call. {@code night} is kept as it is: do not change it afterwards.
     */
    static ConstellationTearSpots of(boolean[][] night, int n, float cell, int seed) {
        ConstellationTearSpots c = SHARED;
        if (c.night == null || c.n != n || c.cell != cell || c.seed != seed || !Arrays.deepEquals(c.night, night)) {
            c.build(night, n, cell, seed);
        }
        return c;
    }

    /** How many times the spots have been worked out (tests). */
    int builds() {
        return builds;
    }

    private void build(boolean[][] night, int n, float cell, int seed) {
        this.night = night;
        this.n = n;
        this.cell = cell;
        this.seed = seed;
        builds++;
        int sub = ConstellationCrack.SUB;
        int size = night.length, cap = 0;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) if (ConstellationCrack.onEdge(night, ci, cj)) cap += sub * sub;
        }
        ensure(cap);
        float step = cell / sub, middle = ConstellationCrack.LINE / 2f;
        int k = 0;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) {
                boolean me = night[ci][cj];
                if (!ConstellationCrack.onEdge(night, ci, cj)) continue;
                for (int a = 0; a < sub; a++) {
                    for (int b = 0; b < sub; b++) {
                        int i = sub * (ci - n) + a, j = sub * (cj - n) + b;
                        float px = (i + 0.5f) * step, py = (j + 0.5f) * step;
                        float d = ConstellationCrack.distanceTo(night, ci, cj, n, cell, px, py, !me, near);
                        float edge = me ? -d : d;
                        float f = Math.abs(edge - middle) / ConstellationCrack.SPREAD;
                        if (f > 1f) continue;
                        // Out of the night, toward the sky.
                        float nx = me ? near[0] - px : px - near[0], ny = me ? near[1] - py : py - near[1];
                        float len = (float) Math.hypot(nx, ny);
                        if (len < 1e-6f) {
                            nx = px;
                            ny = py;
                            len = Math.max(1e-6f, (float) Math.hypot(px, py));
                        }
                        fi[k] = i;
                        fj[k] = j;
                        x[k] = px;
                        y[k] = py;
                        keep[k] = Math.max(ConstellationCrack.SPARSEST, 1f - f * f);
                        outX[k] = nx / len;
                        outY[k] = ny / len;
                        beatPhase[k] = ConstellationCrack.hash(i, j, seed + 31) * 8.0;
                        tripPhase[k] = ConstellationCrack.hash(i, j, seed + 41);
                        k++;
                    }
                }
            }
        }
        count = k;
        lineLength = 0;
        ConstellationCrack.line(night, n, cell, (x0, y0, x1, y1) -> {
            if (lineLength + 4 > line.length) line = Arrays.copyOf(line, Math.max(64, line.length * 2));
            line[lineLength++] = x0;
            line[lineLength++] = y0;
            line[lineLength++] = x1;
            line[lineLength++] = y1;
        });
    }

    /** Room for {@code cap} spots, keeping the arrays when they are already big enough. */
    private void ensure(int cap) {
        if (fi.length >= cap) return;
        int size = Math.max(cap, fi.length * 2);
        fi = new int[size];
        fj = new int[size];
        x = new float[size];
        y = new float[size];
        keep = new float[size];
        outX = new float[size];
        outY = new float[size];
        beatPhase = new double[size];
        tripPhase = new double[size];
    }

    /** The tear's line as rectangles {@code x0, y0, x1, y1} (radii), four floats each, in the first {@link #lineLength()}. */
    float[] line() {
        return line;
    }

    /** How many of {@link #line()}'s floats are the line. */
    int lineLength() {
        return lineLength;
    }

    /** The sparks at {@code time} seconds moving {@code how}, in the order {@link ConstellationCrack#sparks} lists them. */
    void roll(double time, ConstellationCrack.Flow how, Sink out) {
        float jitter = ConstellationCrack.JITTER;
        for (int k = 0; k < count; k++) {
            int i = fi[k], j = fj[k];
            if (how != ConstellationCrack.Flow.STILL) {
                double trip = time * ConstellationCrack.FLOW_RATE + tripPhase[k];
                int t = (int) Math.floor(trip);
                float u = (float) (trip - t);
                if (ConstellationCrack.hash(i, j, seed + 151 * t) >= keep[k]) continue;
                float off = (how == ConstellationCrack.Flow.OUTWARD ? 1f : -1f) * (u - 0.5f) * ConstellationCrack.TRAVEL;
                float jx = (ConstellationCrack.hash(i, j, seed + 151 * t + 1) - 0.5f) * 2f * jitter;
                float jy = (ConstellationCrack.hash(i, j, seed + 151 * t + 2) - 0.5f) * 2f * jitter;
                out.spark(x[k] + outX[k] * off + jx, y[k] + outY[k] * off + jy, (float) Math.sin(Math.PI * u));
                continue;
            }
            int beat = (int) Math.floor(time * ConstellationCrack.TWINKLE + beatPhase[k]);
            if (ConstellationCrack.hash(i, j, seed + 131 * beat) >= keep[k]) continue;
            float jx = (ConstellationCrack.hash(i, j, seed + 131 * beat + 1) - 0.5f) * 2f * jitter;
            float jy = (ConstellationCrack.hash(i, j, seed + 131 * beat + 2) - 0.5f) * 2f * jitter;
            out.spark(x[k] + jx, y[k] + jy, 1f);
        }
    }
}
