package games.brennan.dungeontrain.client.constellation;

import java.util.List;

/**
 * Where the rays that clear blocks out of the constellation's way are aimed, in the picture's GUI
 * units. Pure maths, unit-tested.
 */
final class StarPadding {

    /** The padding round a star where clouds give way, as a multiple of its size. */
    static final float STAR_PADDING = 2f;
    /** The padding round a star that blocks are cleared from, as a multiple of its size: wider than the clouds'. */
    static final float HIDE_PADDING = 3f;

    private StarPadding() {}

    /**
     * A star's centre and rings at its edge, at twice its size and at its padding ({@link #HIDE_PADDING}
     * times its size), so no block the size of a ring gap slips between them.
     */
    static void around(float cx, float cy, float radius, List<float[]> out) {
        out.add(new float[] {cx, cy});
        ring(cx, cy, radius, 6, out);
        ring(cx, cy, radius * 2f, 10, out);
        ring(cx, cy, radius * HIDE_PADDING, 14, out);
    }

    /**
     * A filled disc of {@code radius}, sampled in rings about {@code spacing} apart, so a block anywhere
     * in it that is bigger than a sample gap is met by a ray.
     */
    static void disc(float cx, float cy, float radius, float spacing, List<float[]> out) {
        float step = Math.max(spacing, radius / 8f);
        out.add(new float[] {cx, cy});
        for (float r = step; r < radius + step * 0.5f; r += step) {
            float ringR = Math.min(r, radius);
            int n = Math.max(6, (int) Math.ceil(2 * Math.PI * ringR / step));
            ring(cx, cy, ringR, n, out);
        }
    }

    /**
     * A filled box, a label's, grown by {@code pad} on every side and sampled in a grid no more than
     * {@code spacing} apart, edges and corners included, so a block anywhere behind it is met by a ray.
     */
    static void box(float x0, float y0, float x1, float y1, float pad, float spacing, List<float[]> out) {
        float left = Math.min(x0, x1) - pad, right = Math.max(x0, x1) + pad;
        float top = Math.min(y0, y1) - pad, bottom = Math.max(y0, y1) + pad;
        float step = Math.max(spacing, 0.5f);
        int nx = Math.max(1, (int) Math.ceil((right - left) / step));
        int ny = Math.max(1, (int) Math.ceil((bottom - top) / step));
        for (int i = 0; i <= nx; i++) {
            float x = left + (right - left) * i / nx;
            for (int j = 0; j <= ny; j++) out.add(new float[] {x, top + (bottom - top) * j / ny});
        }
    }

    /**
     * A row of overlapping discs {@code {x, y, radius}} along a label's middle that together cover the
     * label grown by {@code pad} on every side, corners included: each disc's radius is half the grown
     * height over {@code cos 30}, and the centres are one radius apart, ends pulled in so the outermost
     * discs still reach the grown box's ends.
     */
    static void labelDiscs(float x0, float y0, float x1, float y1, float pad, List<float[]> out) {
        float left = Math.min(x0, x1) - pad, right = Math.max(x0, x1) + pad;
        float top = Math.min(y0, y1) - pad, bottom = Math.max(y0, y1) + pad;
        float half = (bottom - top) / 2f, cy = top + half;
        float r = Math.max(half, 0.5f) / (float) Math.cos(Math.PI / 6);
        // the end discs' centres sit half a radius in, so their arcs still reach the box's corners
        float first = left + r / 2f, last = right - r / 2f;
        if (last <= first) {
            float cx = (left + right) / 2f;
            out.add(new float[] {cx, cy, (float) Math.hypot((right - left) / 2f, half) + 1.0e-3f});
            return;
        }
        int n = Math.max(1, (int) Math.ceil((last - first) / r));
        for (int i = 0; i <= n; i++) out.add(new float[] {first + (last - first) * i / n, cy, r});
    }

    private static void ring(float cx, float cy, float r, int n, List<float[]> out) {
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / n;
            out.add(new float[] {cx + r * (float) Math.cos(t), cy + r * (float) Math.sin(t)});
        }
    }
}
