package games.brennan.dungeontrain.client.constellation;

/**
 * Where the player looks opens and closes the sky a cosmic apple opened. Finishing the apple starts a
 * session ({@link #start}): the sky stays open while the player looks into it, and shrinks to
 * {@link #SMALL} of its size when they look past its edge ({@link #AREA} plus {@link #PAD}), until they
 * look into the small patch again. A click while looking outside closes it for good
 * ({@link #click}), and so does running out of points to spend ({@link #points}).
 *
 * <p>The test is always against the sky's size right now, so looking away takes looking past the whole
 * area and looking back takes looking into the small patch. Pure state, unit-tested; fed once a frame
 * by {@link ConstellationClient}.</p>
 */
final class ConstellationGaze {

    /** The star area, in disc radii: the whole disc, which is fitted to the menu's stars. */
    static final float AREA = 1.0f;
    /** How far past the star area (or the small patch) still counts as looking into it, in disc radii. */
    static final float PAD = 0.15f;
    /** How small the sky shrinks when the player looks away: a fifth of its size. */
    static final float SMALL = 0.2f;
    /** How long the sky takes to shrink from full to {@link #SMALL}, or grow back, in seconds. */
    static final float RESIZE_SECONDS = 0.4f;
    /** At or past this size the sky counts as fully open: stars can be picked. */
    static final float FULL = 0.98f;
    /** The last point spent: the sky closes this long after, like the server's views ({@code PerkViewsCloser}). */
    static final long CLOSE_AFTER_LAST_MS = 1500L;

    private boolean open;
    private boolean looking;
    private float size = 1f;
    private int lastPoints;
    private long closeAt = -1L;

    /** An apple was eaten: the sky is open, full size, and stays open while looked at. */
    void start() {
        open = true;
        looking = true;
        size = 1f;
        closeAt = -1L;
    }

    /** Closed for good (until the next apple). */
    void close() {
        open = false;
        looking = false;
        closeAt = -1L;
    }

    /** Leaving a world. */
    void reset() {
        close();
        size = 1f;
        lastPoints = 0;
    }

    boolean open() {
        return open;
    }

    /** Is the player looking into the sky (at its size now, plus padding)? */
    boolean looking() {
        return open && looking;
    }

    /** How big the sky is, {@link #SMALL}..1 of its full size. */
    float size() {
        return size;
    }

    /** Is the sky open, fully grown and looked at: can stars be picked? */
    boolean usable() {
        return open && looking && size >= FULL;
    }

    /** Does a view ray meeting the disc at {@code hit} (radii, or null facing away) fall in a sky of {@code size}? */
    static boolean inside(float[] hit, float size) {
        if (hit == null) return false;
        float r = size * AREA + PAD;
        return hit[0] * hit[0] + hit[1] * hit[1] <= r * r;
    }

    /** One frame: the view ray meets the disc at {@code hit}; the sky grows or shrinks by {@code dt} seconds. */
    void look(float[] hit, float dt) {
        if (!open) return;
        looking = inside(hit, size);
        float step = Math.max(0f, dt) * (1f - SMALL) / RESIZE_SECONDS;
        size = looking ? Math.min(1f, size + step) : Math.max(SMALL, size - step);
    }

    /**
     * A fresh press of either button. While open and looked away from, it closes the sky for good, and
     * true is returned (the click still does what it would). {@code eating}: the press starts a cosmic
     * apple, which never counts.
     */
    boolean click(boolean eating) {
        if (!open || looking || eating) return false;
        close();
        return true;
    }

    /**
     * The client's active points now, at {@code nowMs}. Spending the last one (more than none, then none)
     * closes the sky {@link #CLOSE_AFTER_LAST_MS} later; a new apple's points in the meantime keep it.
     * Only a drop counts: an apple's points can arrive after the eat ends, so none held is no sign.
     */
    void points(int active, long nowMs) {
        if (open && lastPoints > 0 && active <= 0) closeAt = nowMs + CLOSE_AFTER_LAST_MS;
        if (active > 0) closeAt = -1L;
        lastPoints = active;
        if (closeAt >= 0L && nowMs >= closeAt) close();
    }
}
