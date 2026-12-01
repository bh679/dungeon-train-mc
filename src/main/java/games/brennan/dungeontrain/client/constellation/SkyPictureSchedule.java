package games.brennan.dungeontrain.client.constellation;

import java.util.Objects;

/**
 * When the perk sky's picture is drawn again, and when it is let go: a redraw of the whole Perks menu
 * costs several milliseconds, so it happens only when something on it can have changed.
 */
final class SkyPictureSchedule {

    /** The picture redraws at most this often while the crosshair's target stays the same (twinkle, glow). */
    static final long REDRAW_MS = 50;
    /** How long the picture is kept after the last ask (the patch shown, or a window block drawing it). */
    static final long WANTED_GRACE_MS = 1000;
    /** Never asked for. */
    static final long NEVER = Long.MIN_VALUE;

    private SkyPictureSchedule() {}

    /** Is the picture still wanted at {@code now}, last asked for at {@code lastWantedMs}? */
    static boolean keep(long now, long lastWantedMs) {
        return lastWantedMs != NEVER && now - lastWantedMs <= WANTED_GRACE_MS;
    }

    /**
     * Is a redraw due? With no picture yet, always; when what the crosshair is on ({@code target}: a star,
     * a class title, empty sky, or null off the disc) differs from the last drawn, at once, so hover
     * feels instant; else every {@link #REDRAW_MS}.
     */
    static boolean redrawDue(long now, long lastDrawnMs, boolean hasPicture, String target, String drawnTarget) {
        if (!hasPicture || lastDrawnMs == NEVER) return true;
        if (!Objects.equals(target, drawnTarget)) return true;
        return now - lastDrawnMs >= REDRAW_MS;
    }
}
