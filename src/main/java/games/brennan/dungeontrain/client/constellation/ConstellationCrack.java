package games.brennan.dungeontrain.client.constellation;

import java.util.ArrayList;
import java.util.List;

/**
 * The patch opening like a crack into another dimension: glowing cracks branch out from the middle
 * over the sky, the space between them falls away into night. A thin white line marks the tear,
 * always between sky and night so the two never touch, with white sparks just outside it; once the
 * patch is fully open it dims to 70% and stays. Stepping out plays it backwards: the night shrinks
 * back into the cracks and they close up.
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
    /** How long the tear's line takes to dim to {@link #HELD} once the patch is fully open, in seconds. */
    static final float LIFE = 1.4f;
    /** The tear's glow: white. */
    static final int GLOW_RGB = 0xFFFFFF;
    /** How strongly the tear's line shows once the patch is open: it dims to this and stays. */
    static final float HELD = 0.7f;
    /** How much faster the crack closes than it opens. */
    static final float CLOSE_RATE = 1.5f;
    /** The tear's line: how wide, in radii, just outside the night's edge. */
    static final float LINE = 0.012f;
    /** A spark's side, in radii. */
    static final float SPARK = 0.012f;
    /** Spark spots to a cell each way. */
    static final int SUB = 6;
    /** How many times a second each spark spot rolls again (on or off, and a nudge). */
    static final float TWINKLE = 3f;
    /** How far a spark is nudged off its spot, at most, in radii. */
    static final float JITTER = 0.005f;
    /**
     * How far the sparks spread from the middle of the line, each way (into the night and into the
     * sky), in radii: about a quarter cell. Densest on the line, thinning to {@link #SPARSEST} at the ends.
     */
    static final float SPREAD = 0.015f;
    /** In {@link Flow#INWARD} or {@link Flow#OUTWARD}: how far one spark travels, in radii (a third of a cell). */
    static final float TRAVEL = 0.02f;
    /** In {@link Flow#INWARD} or {@link Flow#OUTWARD}: how many trips a spark spot makes a second. */
    static final float FLOW_RATE = 1.2f;

    /** How the sparks move. Set by the dev command. */
    enum Flow {
        /** They twinkle in place. */
        STILL,
        /** Each slides in from the sky toward the line, fading in and out. */
        INWARD,
        /** Each slides out from the line into the sky, fading in and out. */
        OUTWARD
    }

    private static volatile Flow flow = Flow.OUTWARD;

    static Flow flow() {
        return flow;
    }

    static void setFlow(Flow f) {
        flow = f == null ? Flow.OUTWARD : f;
    }

    /** The thinnest the band gets, at the ends of {@link #SPREAD}: this share of spots lit. */
    static final float SPARSEST = 0.12f;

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
     * The tear's line, as rectangles {@code {x0, y0, x1, y1}} in radii: a strip {@link #LINE} wide along
     * every side of a night cell that faces sky, run on past both ends so corners close up. Unbroken,
     * so the sky never touches the night. {@code night[i + n][j + n]}: is cell {@code (i, j)} night now.
     */
    static List<float[]> line(boolean[][] night, int n, float cell) {
        List<float[]> out = new ArrayList<>();
        int size = night.length;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) {
                if (!night[ci][cj]) continue;
                float x0 = (ci - n) * cell, y0 = (cj - n) * cell, x1 = x0 + cell, y1 = y0 + cell;
                if (!isNight(night, ci + 1, cj)) out.add(new float[] {x1, y0 - LINE, x1 + LINE, y1 + LINE});
                if (!isNight(night, ci - 1, cj)) out.add(new float[] {x0 - LINE, y0 - LINE, x0, y1 + LINE});
                if (!isNight(night, ci, cj + 1)) out.add(new float[] {x0 - LINE, y1, x1 + LINE, y1 + LINE});
                if (!isNight(night, ci, cj - 1)) out.add(new float[] {x0 - LINE, y0 - LINE, x1 + LINE, y0});
            }
        }
        return out;
    }

    /**
     * The sparks over the line at {@code time} seconds, as {@code {x, y, alpha}} in radii: on spots
     * {@link #SUB} to a cell each way, within {@link #SPREAD} of the line's middle on both sides, over
     * the night as well as the sky. Nearly every spot on the line is lit, fewer further off it. Each
     * spot rolls again {@link #TWINKLE} times a second, on its own beat, to light or not and to shift a
     * little, so the band never stands still. With a moving {@link #flow()} each spot's spark instead
     * travels {@link #TRAVEL} across the line, in or out, fading in and out, {@link #FLOW_RATE} trips a
     * second. Worked out afresh each frame, so it follows the edge.
     */
    static List<float[]> sparks(boolean[][] night, int n, float cell, int seed, double time) {
        return sparks(night, n, cell, seed, time, flow);
    }

    static List<float[]> sparks(boolean[][] night, int n, float cell, int seed, double time, Flow how) {
        float[] near = new float[2];
        List<float[]> out = new ArrayList<>();
        int size = night.length;
        float step = cell / SUB, middle = LINE / 2f;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) {
                boolean me = night[ci][cj];
                if (!onEdge(night, ci, cj)) continue;
                for (int a = 0; a < SUB; a++) {
                    for (int b = 0; b < SUB; b++) {
                        int fi = SUB * (ci - n) + a, fj = SUB * (cj - n) + b;
                        float x = (fi + 0.5f) * step, y = (fj + 0.5f) * step;
                        // From the night's edge: + out into the sky, - in over the night.
                        float d = distanceTo(night, ci, cj, n, cell, x, y, !me, near);
                        float edge = me ? -d : d;
                        float f = Math.abs(edge - middle) / SPREAD;
                        if (f > 1f) continue;
                        float keep = Math.max(SPARSEST, 1f - f * f);
                        if (how != Flow.STILL) {
                            double trip = time * FLOW_RATE + hash(fi, fj, seed + 41);
                            int k = (int) Math.floor(trip);
                            float u = (float) (trip - k);
                            if (hash(fi, fj, seed + 151 * k) >= keep) continue;
                            // Out of the night, toward the sky.
                            float nx = me ? near[0] - x : x - near[0], ny = me ? near[1] - y : y - near[1];
                            float len = (float) Math.hypot(nx, ny);
                            if (len < 1e-6f) {
                                nx = x;
                                ny = y;
                                len = Math.max(1e-6f, (float) Math.hypot(x, y));
                            }
                            float off = (how == Flow.OUTWARD ? 1f : -1f) * (u - 0.5f) * TRAVEL;
                            float jx = (hash(fi, fj, seed + 151 * k + 1) - 0.5f) * 2f * JITTER;
                            float jy = (hash(fi, fj, seed + 151 * k + 2) - 0.5f) * 2f * JITTER;
                            out.add(new float[] {x + nx / len * off + jx, y + ny / len * off + jy,
                                (float) Math.sin(Math.PI * u)});
                            continue;
                        }
                        int beat = (int) Math.floor(time * TWINKLE + hash(fi, fj, seed + 31) * 8.0);
                        if (hash(fi, fj, seed + 131 * beat) >= keep) continue;
                        float jx = (hash(fi, fj, seed + 131 * beat + 1) - 0.5f) * 2f * JITTER;
                        float jy = (hash(fi, fj, seed + 131 * beat + 2) - 0.5f) * 2f * JITTER;
                        out.add(new float[] {x + jx, y + jy, 1f});
                    }
                }
            }
        }
        return out;
    }

    private static boolean isNight(boolean[][] night, int i, int j) {
        return i >= 0 && j >= 0 && i < night.length && j < night.length && night[i][j];
    }

    /** Does cell {@code (ci, cj)} touch a cell of the other kind (night next to sky, or sky next to night)? */
    private static boolean onEdge(boolean[][] night, int ci, int cj) {
        boolean me = night[ci][cj];
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                if (isNight(night, ci + di, cj + dj) != me) return true;
            }
        }
        return false;
    }

    /**
     * Distance from {@code (x, y)} to the nearest cell next to {@code (ci, cj)} that is night
     * ({@code toNight}) or sky (not), with the nearest point of it put in {@code near}. Past the grid's
     * edge counts as sky.
     */
    private static float distanceTo(boolean[][] night, int ci, int cj, int n, float cell, float x, float y,
                                    boolean toNight, float[] near) {
        float best = Float.MAX_VALUE;
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                int i = ci + di, j = cj + dj;
                if (isNight(night, i, j) != toNight) continue;
                float x0 = (i - n) * cell, y0 = (j - n) * cell;
                float px = Math.max(x0, Math.min(x, x0 + cell)), py = Math.max(y0, Math.min(y, y0 + cell));
                // squared: one root for the nearest only (this runs for every spark spot, every frame)
                float dx = x - px, dy = y - py, dist = dx * dx + dy * dy;
                if (dist < best) {
                    best = dist;
                    near[0] = px;
                    near[1] = py;
                }
            }
        }
        return best == Float.MAX_VALUE ? best : (float) Math.sqrt(best);
    }

    /** How strongly the tear shows {@code seconds} into the opening: full while it opens, then down to {@link #HELD}. */
    static float glow(float seconds) {
        return 1f - (1f - HELD) * ease((seconds - OPEN_SECONDS) / LIFE);
    }

    /** How strongly the menu's picture (stars, links, names) shows: none until the cracks have spread. */
    static float reveal(float p) {
        return clamp01((p - SNAP) / 0.3f);
    }

    /** Where the opening's clock stops once fully open (the line dimmed), in seconds. */
    static float endSeconds() {
        return OPEN_SECONDS + LIFE;
    }

    // ---- one opening's clock ------------------------------------------------------------------------

    /**
     * The opening the client is playing: its clock and its cracks. The clock runs forward while the
     * player stands in a carpet, up to {@link #endSeconds()}, and back to 0 once they step out, so
     * closing is the opening played backwards. Render thread only.
     */
    static final class Opening {
        private float seconds;
        private int seed = 0x5eed;
        private float[][][] branches;
        private int count;
        private float size = 1f;

        /** How big the opening is, as a share of its full size: below 1 while the player looks away ({@link ConstellationGaze}). */
        float size() {
            return size;
        }

        void size(float share) {
            size = clamp01(share);
        }

        /** Step by {@code dt} real seconds, forward while {@code inside}, else backward. From closed, new cracks. */
        void advance(float dt, boolean inside) {
            float step = Math.max(0f, dt) * speed;
            if (inside) {
                freshFromClosed();
                seconds = Math.min(endSeconds(), seconds + step);
            } else {
                seconds = Math.max(0f, seconds - step * CLOSE_RATE);
            }
        }

        /**
         * Opened by eating a cosmic apple: at least {@code eaten} (0..1) of the way to fully open, so the
         * crack is fully open on the last bite. Never past {@link #OPEN_SECONDS} (the carpet takes it on
         * from there) and never back: a crack already further open stays.
         */
        void openTo(float eaten) {
            float target = clamp01(eaten) * OPEN_SECONDS;
            if (target <= 0f) return;
            freshFromClosed();
            seconds = Math.max(seconds, target);
        }

        private void freshFromClosed() {
            if (seconds > 0f) return;
            seed = 0x5eed + 7919 * ++count;
            branches = ConstellationCrack.branches(seed);
        }

        /** Is any of the patch showing? */
        boolean shown() {
            return seconds > 0f;
        }

        /** Closed at once: leaving a world. */
        void reset() {
            seconds = 0f;
            size = 1f;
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

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /**
     * Where a shrunk opening's edge sits for cell {@code (i, j)}: at most {@code limit} radii out, give or
     * take a cell's worth, so the edge crumbles like the rest of the tear rather than cutting a circle.
     */
    static boolean pastShrunkEdge(int i, int j, float limit, int seed) {
        float cell = ConstellationCrumble.CELL;
        float r = (float) Math.hypot((i + 0.5f) * cell, (j + 0.5f) * cell);
        return r > limit + (hash(i, j, seed + 17) - 0.5f) * 2f * cell;
    }

    private static float hash(int i, int j, int s) {
        int h = (i * 73856093) ^ (j * 19349663) ^ (s * 83492791);
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }
}
