package games.brennan.dungeontrain.client.live;

/**
 * How long a Live Eye holder may sit on the pause menu before the eye is offered to viewers. Pure rules;
 * {@link LiveEyeAfkOffer} runs the clock and {@link LiveEyePauseBar} draws it.
 *
 * <p>A new Live Eye starts with {@link #START_MS}. The pause menu spends it in real time, and playing earns
 * it back slowly ({@link #REFILL_MS} from empty to {@link #MAX_MS}), so opening and closing the menu does not
 * buy a fresh wait. It belongs to one Live Eye ({@code eyeId}): the same eye keeps its time across a
 * reconnect, another starts over.</p>
 *
 * @param eyeId  the Live Eye this time belongs to
 * @param leftMs time left, {@code 0..MAX_MS}
 */
record LiveEyeAwayTime(String eyeId, double leftMs) {

    /** The most time a Live Eye can hold (2 min). */
    static final double MAX_MS = 120_000.0;

    /** What a new Live Eye starts with (20 s). */
    static final double START_MS = 20_000.0;

    /** Playing time that fills it from empty to {@link #MAX_MS} (20 min). */
    static final double REFILL_MS = 1_200_000.0;

    static LiveEyeAwayTime fresh(String eyeId) {
        return new LiveEyeAwayTime(eyeId, START_MS);
    }

    /** This time if it is {@code eyeId}'s, else a new eye's. */
    LiveEyeAwayTime forEye(String eyeId) {
        return this.eyeId.equals(eyeId) ? this : fresh(eyeId);
    }

    /** After {@code elapsedMs} on the pause menu (spent) or off it (earned back). */
    LiveEyeAwayTime after(double elapsedMs, boolean onGameMenu) {
        double elapsed = Math.max(0.0, elapsedMs);
        double next = onGameMenu ? leftMs - elapsed : leftMs + elapsed * MAX_MS / REFILL_MS;
        return new LiveEyeAwayTime(eyeId, Math.max(0.0, Math.min(MAX_MS, next)));
    }

    LiveEyeAwayTime spent() {
        return new LiveEyeAwayTime(eyeId, 0.0);
    }

    boolean isSpent() {
        return leftMs <= 0.0;
    }

    /** Share of {@link #MAX_MS} left, {@code 0..1}: the bar's fill. */
    static double fraction(double leftMs) {
        return Math.max(0.0, Math.min(1.0, leftMs / MAX_MS));
    }

    /** {@code m:ss}, rounded up so it reads 0:00 only once the time is gone. */
    static String clock(double leftMs) {
        int seconds = (int) Math.ceil(Math.max(0.0, leftMs) / 1000.0);
        int secondsPart = seconds % 60;
        return seconds / 60 + ":" + (secondsPart < 10 ? "0" : "") + secondsPart;
    }
}
