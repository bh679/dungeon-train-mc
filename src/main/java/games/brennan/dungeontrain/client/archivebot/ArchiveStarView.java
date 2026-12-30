package games.brennan.dungeontrain.client.archivebot;

import java.util.List;

/**
 * Which part of the constellation is on screen: the point of the tree at the middle, and screen pixels per
 * tree unit. Immutable; every move returns a new one.
 */
record ArchiveStarView(double cx, double cy, double zoom) {

    static final double MIN_ZOOM = 0.06;
    static final double MAX_ZOOM = 0.7;
    /** The closest a fit goes, so one lone star doesn't fill the map. */
    static final double FIT_ZOOM = 0.35;
    static final double STEP = 1.25;

    /** The view that shows every one of {@code points} (each an x and a y) with {@code pad} pixels to spare. */
    static ArchiveStarView fit(List<double[]> points, int w, int h, int pad) {
        if (points.isEmpty()) return new ArchiveStarView(0, 0, FIT_ZOOM);
        double x0 = Double.MAX_VALUE;
        double y0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE;
        double y1 = -Double.MAX_VALUE;
        for (double[] p : points) {
            x0 = Math.min(x0, p[0]);
            y0 = Math.min(y0, p[1]);
            x1 = Math.max(x1, p[0]);
            y1 = Math.max(y1, p[1]);
        }
        double zoom = Math.min(Math.max(1, w - pad * 2) / Math.max(1, x1 - x0), Math.max(1, h - pad * 2) / Math.max(1, y1 - y0));
        return new ArchiveStarView((x0 + x1) / 2, (y0 + y1) / 2, Math.max(MIN_ZOOM, Math.min(FIT_ZOOM, zoom)));
    }

    /** Where tree x is, in pixels from the middle of the map. */
    double sx(double x) {
        return (x - cx) * zoom;
    }

    double sy(double y) {
        return (y - cy) * zoom;
    }

    /** Dragged by this many pixels; the middle never leaves {@code 0..size}. */
    ArchiveStarView dragged(double dx, double dy, double size) {
        return new ArchiveStarView(clamp(cx - dx / zoom, 0, size), clamp(cy - dy / zoom, 0, size), zoom);
    }

    /** Zoomed by {@code factor}, keeping what is {@code (mx, my)} pixels from the middle where it is. */
    ArchiveStarView zoomed(double factor, double mx, double my, double size) {
        double next = clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        return new ArchiveStarView(clamp(cx + mx / zoom - mx / next, 0, size), clamp(cy + my / zoom - my / next, 0, size), next);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
