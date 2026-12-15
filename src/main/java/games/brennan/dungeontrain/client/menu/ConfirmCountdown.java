package games.brennan.dungeontrain.client.menu;

/**
 * The wait in front of a confirmation that loses items ({@link AbandonConfirmScreen},
 * {@link NewRunConfirmScreen}): it must run out before a press confirms. Pressing on through it is
 * allowed to hurry it: the {@link #SKIP_PRESSES}th press cuts what is left to {@link #SKIP_TO_MS}.
 *
 * <p>Owned by the screen, not its button: a resize rebuilds the buttons and must not restart the wait.
 * Times are real time ({@code Util.getMillis}), so it runs while the game is paused.</p>
 */
final class ConfirmCountdown {

    static final int SKIP_PRESSES = 5;
    static final long SKIP_TO_MS = 1_000L;

    private long readyAtMs;
    private int presses;

    /** @param waitMs how long the screen makes the player wait, counted from {@code nowMs} */
    ConfirmCountdown(long nowMs, long waitMs) {
        this.readyAtMs = nowMs + waitMs;
    }

    boolean isReady(long nowMs) {
        return nowMs >= readyAtMs;
    }

    /** Whole seconds left, rounded up; 0 only once {@link #isReady}. */
    int secondsLeft(long nowMs) {
        return (int) Math.ceilDiv(Math.max(0L, readyAtMs - nowMs), 1_000L);
    }

    /**
     * One press of the button.
     *
     * @return true when it confirms; a press during the wait never does, it only counts toward the skip
     */
    boolean press(long nowMs) {
        if (isReady(nowMs)) return true;
        presses++;
        if (presses == SKIP_PRESSES) readyAtMs = Math.min(readyAtMs, nowMs + SKIP_TO_MS);
        return false;
    }
}
