package games.brennan.dungeontrain.client.perks;

/**
 * The maths of {@link ThrowableOutline}'s glow, on plain numbers so it can be tested without a game: how
 * strong the outline is at each pixel around an item's shape, solid against it and fading outward.
 */
final class OutlineGlow {

    /** How far the glow reaches past the shape, in GUI pixels. */
    static final int THICKNESS = 2;
    /** Reach past {@link #THICKNESS} that still counts, so the glow's corners are rounded rather than cut. */
    private static final double ROUNDING = 0.5;

    private OutlineGlow() {}

    /**
     * The glow's alpha (0 to 1) for a square {@code shape} of {@code size} pixels a side, {@code scale} of them to
     * a GUI pixel. The result is {@link #THICKNESS} GUI pixels bigger on every side, row by row; 0 under the shape.
     */
    static float[] alphas(boolean[] shape, int size, int scale) {
        int margin = THICKNESS * scale;
        int side = size + 2 * margin;
        int reach = (int) Math.ceil((THICKNESS + ROUNDING) * scale);
        float[] out = new float[side * side];
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                out[y * side + x] = strength(nearest(shape, size, x - margin, y - margin, reach) / scale);
            }
        }
        return out;
    }

    /** The glow's strength {@code distance} GUI pixels from the shape. */
    static float strength(double distance) {
        if (distance <= 0 || distance >= THICKNESS + ROUNDING) return 0f;
        return (float) Math.min(1.0, 1.0 - (distance - 1.0) / THICKNESS);
    }

    /** Distance from (x, y) to the nearest pixel of the shape, or infinity when none is within {@code reach}. */
    private static double nearest(boolean[] shape, int size, int x, int y, int reach) {
        int best = Integer.MAX_VALUE;
        for (int sy = Math.max(0, y - reach); sy <= Math.min(size - 1, y + reach); sy++) {
            for (int sx = Math.max(0, x - reach); sx <= Math.min(size - 1, x + reach); sx++) {
                if (shape[sy * size + sx]) best = Math.min(best, (sx - x) * (sx - x) + (sy - y) * (sy - y));
            }
        }
        return best == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : Math.sqrt(best);
    }
}
