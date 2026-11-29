package games.brennan.dungeontrain.client.constellation;

import java.util.ArrayList;
import java.util.List;

/**
 * The patch opening like a crack into another dimension: glowing cracks branch out from the middle
 * over the sky, the space between them falls away into night, and the glowing crack bits then fade
 * away where they are as the opening sweeps past them.
 *
 * <p>Plays once each time the patch opens from closed; closing is the plain fade. Coordinates are
 * patch radii, the same grid as {@link ConstellationCrumble}. Pure maths, unit-tested; the one
 * {@link Opening} the client keeps is fed real seconds once a frame.</p>
 */
final class ConstellationCrack {

    /** How long the cracks take to open the patch fully, in seconds. */
    static final float OPEN_SECONDS = 2.0f;
    /** How far open (0..1) the cracks are when their glowing bits stop being cracks and start to leave. */
    static final float SNAP = 0.6f;
    /** How long one glowing bit takes to fade away, in seconds. */
    static final float LIFE = 1.4f;
    /** A bit leaves up to this much later than the opening reaches it, so they don't go in lockstep. */
    static final float STAGGER = 0.25f;
    /** The crack's glow: the pink-violet of the menu's lit links. */
    static final int GLOW_RGB = 0xC9B8FF;
    /** A glowing bit's side, as a fraction of a cell. */
    static final float BIT_SIZE = 0.5f;
    /** Glowing bits are scattered on a grid this fine (radii): two to a cell each way. */
    static final float GLOW_STEP = 0.03f;
    /** How wide the glowing band along each crack's edge is, in radii. */
    static final float GLOW_WIDTH = 0.06f;
    /** How many of the band's grid points carry a bit, so they read as scattered sparks. */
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
     * The glowing bits along the cracks' edges at {@code p} open, as {@code {x, y}} in radii: a band just
     * outside what has opened, on the fine {@link #GLOW_STEP} grid, about half its points lit.
     */
    static List<float[]> glowPoints(float p, float[][][] branches, int seed) {
        List<float[]> out = new ArrayList<>();
        if (p >= 1f) return out;
        float grow = ease(p / 0.55f), fill = ease((p - 0.45f) / 0.55f);
        float inner = 0.03f + fill * 0.4f;
        int n = (int) Math.ceil(2.2f / GLOW_STEP);
        for (int i = -n; i < n; i++) {
            for (int j = -n; j < n; j++) {
                if (hash(i, j, seed + 21) >= GLOW_KEEP) continue;
                float x = (i + 0.5f) * GLOW_STEP, y = (j + 0.5f) * GLOW_STEP;
                float r = (float) Math.hypot(x, y);
                if (fill > 0f && r < fill * FILL_REACH) continue;
                float m = Float.MAX_VALUE;
                for (float[][] b : branches) m = Math.min(m, nearAlong(x, y, b, grow));
                if (m >= inner && m < inner + GLOW_WIDTH) out.add(new float[] {x, y});
            }
        }
        return out;
    }

    /** How strongly the menu's picture (stars, links, names) shows: none until the cracks have spread. */
    static float reveal(float p) {
        return clamp01((p - SNAP) / 0.3f);
    }

    // ---- the glowing bits leaving -------------------------------------------------------------------

    /** One glowing bit: where it was a crack, and when it starts to fade (seconds into the opening). */
    record Bit(float x, float y, float leaves) {}

    /** The glowing bits at {@link #SNAP}, each fading as the opening reaches it. */
    static List<Bit> bits(float[][][] branches, int seed) {
        List<Bit> out = new ArrayList<>();
        for (float[] g : glowPoints(SNAP, branches, seed)) {
            float x = g[0], y = g[1], r = (float) Math.hypot(x, y);
            float reached = Math.max(SNAP, 0.45f + 0.55f * invEase(Math.min(1f, r / FILL_REACH)));
            float roll = hash(Math.round(x / GLOW_STEP * 2), Math.round(y / GLOW_STEP * 2), seed + 11);
            out.add(new Bit(x, y, reached * OPEN_SECONDS + roll * STAGGER));
        }
        return out;
    }

    /** How strongly a bit still glows {@code u} (0..1) of the way through fading. */
    static float fading(float u) {
        return 1f - ease(u);
    }

    /** The last moment anything of the opening still moves, in seconds. */
    static float endSeconds() {
        return OPEN_SECONDS + STAGGER + LIFE;
    }

    // ---- one opening's clock ------------------------------------------------------------------------

    /** The opening the client is playing: its time, its cracks and its bits. Render thread only. */
    static final class Opening {
        private float seconds = Float.MAX_VALUE;
        private int seed;
        private float[][][] branches;
        private List<Bit> bits;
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
                    bits = null;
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

        /** The bits, worked out once per opening. */
        List<Bit> bits() {
            if (bits == null) bits = ConstellationCrack.bits(branches(), seed);
            return bits;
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
