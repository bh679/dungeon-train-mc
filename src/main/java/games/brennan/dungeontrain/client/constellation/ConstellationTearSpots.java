package games.brennan.dungeontrain.client.constellation;

import java.util.Arrays;
import java.util.List;

/**
 * The tear's line and spark spots for one night grid ({@link ConstellationCrack#sparks}), worked out once
 * and kept while the grid stays the same: where each spot sits, how likely it is to light, and which way
 * it travels. Only the rolls that change with time ({@link #roll}) are done each frame, so the sparks
 * come out exactly as {@link ConstellationCrack#sparks} has always made them, with no per-frame garbage.
 *
 * <p>Render thread only (the one cached grid is shared).</p>
 */
final class ConstellationTearSpots {

    /** Takes one spark, {@code (x, y)} in radii at {@code alpha}. */
    interface Sink {
        void spark(float x, float y, float alpha);
    }

    private static ConstellationTearSpots last;

    private final boolean[][] night;
    private final int n, seed;
    private final float cell;
    private final int count;
    private final int[] fi, fj;
    private final float[] x, y, keep, outX, outY;
    private final double[] beatPhase, tripPhase;
    private final float[] line;

    /** The spots for {@code night}, kept from the last call while the grid, cell size and seed match. */
    static ConstellationTearSpots of(boolean[][] night, int n, float cell, int seed) {
        ConstellationTearSpots c = last;
        if (c != null && c.n == n && c.cell == cell && c.seed == seed && Arrays.deepEquals(c.night, night)) return c;
        c = new ConstellationTearSpots(night, n, cell, seed);
        last = c;
        return c;
    }

    private ConstellationTearSpots(boolean[][] night, int n, float cell, int seed) {
        this.night = night;
        this.n = n;
        this.cell = cell;
        this.seed = seed;
        int sub = ConstellationCrack.SUB;
        int size = night.length, cap = 0;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) if (ConstellationCrack.onEdge(night, ci, cj)) cap += sub * sub;
        }
        int[] spotI = new int[cap], spotJ = new int[cap];
        float[] sx = new float[cap], sy = new float[cap], sk = new float[cap], ox = new float[cap], oy = new float[cap];
        double[] bp = new double[cap], tp = new double[cap];
        float[] near = new float[2];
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
                        spotI[k] = i;
                        spotJ[k] = j;
                        sx[k] = px;
                        sy[k] = py;
                        sk[k] = Math.max(ConstellationCrack.SPARSEST, 1f - f * f);
                        ox[k] = nx / len;
                        oy[k] = ny / len;
                        bp[k] = ConstellationCrack.hash(i, j, seed + 31) * 8.0;
                        tp[k] = ConstellationCrack.hash(i, j, seed + 41);
                        k++;
                    }
                }
            }
        }
        this.count = k;
        this.fi = spotI;
        this.fj = spotJ;
        this.x = sx;
        this.y = sy;
        this.keep = sk;
        this.outX = ox;
        this.outY = oy;
        this.beatPhase = bp;
        this.tripPhase = tp;
        List<float[]> rects = ConstellationCrack.line(night, n, cell);
        float[] flat = new float[rects.size() * 4];
        for (int r = 0; r < rects.size(); r++) System.arraycopy(rects.get(r), 0, flat, r * 4, 4);
        this.line = flat;
    }

    /** The tear's line as rectangles {@code x0, y0, x1, y1} (radii), four floats each. Do not change it. */
    float[] line() {
        return line;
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
