package games.brennan.dungeontrain.client;

/**
 * How long a "this is happening to you" icon stays up: on at once, and for {@link #GRACE_TICKS} after the
 * cause stops, so a jump, a step behind a post or a lull between gusts doesn't make it flicker. Pure.
 */
final class EffectGrace {

    /** Ticks the icon outlasts its cause (2 s). */
    static final int GRACE_TICKS = 40;

    private EffectGrace() {}

    /** Ticks left to show the icon, given the {@code left} of last tick. 0 means hide it. */
    static int next(int left, boolean acting) {
        return acting ? GRACE_TICKS : Math.max(0, left - 1);
    }
}
