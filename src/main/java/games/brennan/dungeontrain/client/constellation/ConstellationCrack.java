package games.brennan.dungeontrain.client.constellation;

import java.util.ArrayList;
import java.util.List;

/**
 * The patch opening like a crack into another dimension: glowing cracks branch out from the middle
 * over the sky, the space between them falls away into night. Pink glowing bits mark the tear: they
 * sit only where sky meets night, moving out with the edge as the night spreads, and fade once the
 * patch is fully open.
 *
 * <p>Plays once each time the patch opens from closed; closing is the plain fade. Coordinates are
 * patch radii, the same grid as {@link ConstellationCrumble}. Pure maths, unit-tested; the one
 * {@link Opening} the client keeps is fed real seconds once a frame.</p>
 */
final class ConstellationCrack {

    /** How long the cracks take to open the patch fully, in seconds. */
    static final float OPEN_SECONDS = 2.0f;
    /** How far open (0..1) the cracks are when the menu's picture starts to show through them. */
    static final float SNAP = 0.6f;
    /** How long the tear's glow takes to fade once the patch is fully open, in seconds. */
    static final float LIFE = 1.4f;
    /** The tear's glow: white. */
    static final int GLOW_RGB = 0xFFFFFF;
    /** A glowing bit's side, as a fraction of a cell. */
    static final float BIT_SIZE = 0.5f;
    /** How far into the sky from the night's edge the bits reach, in radii (about one cell). */
    static final float GLOW_WIDTH = 0.05f;
    /**
     * Bits this close to the night are always lit: an unbroken row, corners included, so the sky
     * never touches the night directly. Past it, out to {@link #GLOW_WIDTH}, they are scattered.
     */
    static final float BARRIER = 0.025f;
    /** How many of the edge's points carry a bit, so they read as scattered sparks. */
    static final float GLOW_KEEP = 0.55f;

    private static final int BRANCHES = 7, HOPS = 6;
    private static final float HOP = 0.25f, TWIST = 0.9f, FILL_REACH = 2.0f;

    /** How fast the opening plays: 1 is the designed pace. Set by the dev command. */
    private static volatile float speed = 1f;

    static float speed() {
        return speed;
    }

    static void setSpeed(float v) {
        speed = Math.max(0.05f, Math.min(20f, v));
    }

    private ConstellationCrack() {}

    // ---- the cracks ---------------------------------------------------------------------------------

    /** The crack lines for one opening: {@link #BRANCHES} polylines from the middle, each {@code {xs, ys}}. */
    static float[][][] branches(int seed) {
        float[][][] out = new float[BRANCHES][2][HOPS + 1];
        for (int b = 0; b < BRANCHES; b++) {
            double ang = b * 2 * Math.PI / BRANCHES + hash(b, 1, seed);
            float x = 0f, y = 0f;
            for (int q = 1; q <= HOPS; q++) {
                ang += (hash(b, q, seed + 9) - 0.5) * TWIST;
                x += (float) (Math.cos(ang) * HOP);
                y += (float) (Math.sin(ang) * HOP);
                out[b][0][q] = x;
                out[b][1][q] = y;
            }
        }
        return out;
    }

    /** Nothing here yet. */
    static final int SKY = 0;
    /** Opened: the patch shows here. */
    static final int OPEN = 1;
    /** A glowing crack. */
    static final int GLOW = 2;

    /** What cell {@code (i, j)} is at {@code p} (0..1) open: {@link #SKY}, {@link #OPEN} or {@link #GLOW}. */
    static int at(int i, int j, float p, float[][][] branches, int seed) {
        float cell = ConstellationCrumble.CELL;
        float x = (i + 0.5f) * cell, y = (j + 0.5f) * cell;
        if (p >= 1f) return OPEN;
        float grow = ease(p / 0.55f), fill = ease((p - 0.45f) / 0.55f);
        float r = (float) Math.hypot(x, y);
        if (fill > 0f && r < fill * FILL_REACH + (hash(i, j, seed + 6) - 0.5f) * 0.2f) return OPEN;
        float m = Float.MAX_VALUE;
        for (float[][] b : branches) m = Math.min(m, nearAlong(x, y, b, grow));
        if (m < 0.03f + fill * 0.4f) return OPEN;
        return m < 0.05f + fill * 0.4f ? GLOW : SKY;
    }

    /**
     * The tear's glowing bits, as {@code {x, y}} in radii: points on the sky side of the night's edge,
     * two to a cell each way. The row against the night is solid ({@link #BARRIER}); the row past it
     * is about half lit. {@code night[i + n][j + n]} says whether cell
     * {@code (i, j)} is night now. Worked out afresh each frame, so the bits are always on the edge.
     */
    static List<float[]> edgePoints(boolean[][] night, int n, float cell, int seed) {
        List<float[]> out = new ArrayList<>();
        int size = night.length;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) {
                if (night[ci][cj] || !nextToNight(night, ci, cj)) continue;
                for (int a = 0; a < 2; a++) {
                    for (int b = 0; b < 2; b++) {
                        int fi = 2 * (ci - n) + a, fj = 2 * (cj - n) + b;
                        float x = (fi + 0.5f) * cell / 2f, y = (fj + 0.5f) * cell / 2f;
                        float d = toNight(night, ci, cj, n, cell, x, y);
                        if (d > GLOW_WIDTH) continue;
                        if (d > BARRIER && hash(fi, fj, seed + 21) >= GLOW_KEEP) continue;
                        out.add(new float[] {x, y});
                    }
                }
            }
        }
        return out;
    }

    private static boolean nextToNight(boolean[][] night, int ci, int cj) {
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                int i = ci + di, j = cj + dj;
                if (i >= 0 && j >= 0 && i < night.length && j < night.length && night[i][j]) return true;
            }
        }
        return false;
    }

    /** Distance from {@code (x, y)} to the nearest night cell among cell {@code (ci, cj)}'s neighbours. */
    private static float toNight(boolean[][] night, int ci, int cj, int n, float cell, float x, float y) {
        float best = Float.MAX_VALUE;
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                int i = ci + di, j = cj + dj;
                if (i < 0 || j < 0 || i >= night.length || j >= night.length || !night[i][j]) continue;
                float x0 = (i - n) * cell, y0 = (j - n) * cell;
                float dx = Math.max(0f, Math.max(x0 - x, x - (x0 + cell)));
                float dy = Math.max(0f, Math.max(y0 - y, y - (y0 + cell)));
                best = Math.min(best, (float) Math.hypot(dx, dy));
            }
        }
        return best;
    }

    /** How strongly the tear glows {@code seconds} into the opening: full while it opens, then fading. */
    static float glow(float seconds) {
        return fading((seconds - OPEN_SECONDS) / LIFE);
    }

    /** How strongly the menu's picture (stars, links, names) shows: none until the cracks have spread. */
    static float reveal(float p) {
        return clamp01((p - SNAP) / 0.3f);
    }

    /** How strongly a bit still glows {@code u} (0..1) of the way through fading. */
    static float fading(float u) {
        return 1f - ease(clamp01(u));
    }

    /** The last moment anything of the opening still moves, in seconds. */
    static float endSeconds() {
        return OPEN_SECONDS + LIFE;
    }

    // ---- one opening's clock ------------------------------------------------------------------------

    /** The opening the client is playing: its time and its cracks. Render thread only. */
    static final class Opening {
        private float seconds = Float.MAX_VALUE;
        private int seed;
        private float[][][] branches;
        private int count;

        /**
         * Step by {@code dt} real seconds. {@code shown}: is the patch drawn at all; {@code inside}: is the
         * player opening it. Closed starts the next one fresh; stepping out mid-way skips to the end.
         */
        void advance(float dt, boolean shown, boolean inside) {
            if (!shown) {
                if (seconds != 0f) {
                    seconds = 0f;
                    seed = 0x5eed + 7919 * ++count;
                    branches = ConstellationCrack.branches(seed);
                }
                return;
            }
            seconds = inside ? seconds + Math.max(0f, dt) * speed : Float.MAX_VALUE;
        }

        /** Is it still playing? Once done the patch is drawn as it always was. */
        boolean active() {
            return seconds < endSeconds();
        }

        /** How far open the cracks are, 0..1. */
        float progress() {
            return clamp01(seconds / OPEN_SECONDS);
        }

        float seconds() {
            return seconds;
        }

        int seed() {
            return seed;
        }

        float[][][] branches() {
            if (branches == null) branches = ConstellationCrack.branches(seed);
            return branches;
        }

    }

    // ---- maths --------------------------------------------------------------------------------------

    /** Distance from {@code (x, y)} to the first {@code frac} of polyline {@code b}. */
    private static float nearAlong(float x, float y, float[][] b, float frac) {
        float[] xs = b[0], ys = b[1];
        int n = xs.length - 1;
        float lim = frac * n, m = Float.MAX_VALUE;
        for (int q = 0; q < n && q < lim; q++) {
            float e = Math.min(1f, lim - q);
            float bx = xs[q] + (xs[q + 1] - xs[q]) * e, by = ys[q] + (ys[q + 1] - ys[q]) * e;
            m = Math.min(m, segment(x, y, xs[q], ys[q], bx, by));
        }
        return m;
    }

    private static float segment(float x, float y, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        float t = l2 <= 0f ? 0f : clamp01(((x - ax) * dx + (y - ay) * dy) / l2);
        return (float) Math.hypot(x - ax - t * dx, y - ay - t * dy);
    }

    static float ease(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    static float invEase(float v) {
        float lo = 0f, hi = 1f;
        for (int k = 0; k < 20; k++) {
            float mid = (lo + hi) / 2f;
            if (ease(mid) < v) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float hash(int i, int j, int s) {
        int h = (i * 73856093) ^ (j * 19349663) ^ (s * 83492791);
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }
}
