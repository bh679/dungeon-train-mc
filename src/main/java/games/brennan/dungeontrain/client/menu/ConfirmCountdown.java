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

    private static final long MINUTE_SEC = 60L;
    private static final long HOUR_SEC = 60L * MINUTE_SEC;
    /** A run shorter than this has little to lose: stepping off it has no wait. */
    static final long SHORT_RUN_SEC = 15L * MINUTE_SEC;
    static final long LONG_RUN_SEC = HOUR_SEC;
    static final long VERY_LONG_RUN_SEC = 10L * HOUR_SEC;
    static final long STEP_OFF_WAIT_MS = 3_000L;
    static final long STEP_OFF_LONG_WAIT_MS = 5_000L;
    static final long STEP_OFF_VERY_LONG_WAIT_MS = 10_000L;

    /** Boarding a new run outside the tribute room, and out of it when what is at stake can't be read. */
    static final long NEW_RUN_WAIT_MS = 10_000L;
    /** Sixteenths of an emerald: with nothing kept to compare against, less than one emerald is no loss. */
    static final long TRIFLE_VALUE = 16L;
    /** 100 emeralds, in sixteenths: losing less than this never waits longer than {@link #SMALL_LOSS_MAX_WAIT_MS}. */
    static final long SMALL_LOSS_VALUE = 1_600L;
    static final long SMALL_LOSS_MAX_WAIT_MS = 7_000L;
    /** 500 emeralds, in sixteenths: losing less than this never waits longer than {@link #MEDIUM_LOSS_MAX_WAIT_MS}. */
    static final long MEDIUM_LOSS_VALUE = 8_000L;
    static final long MEDIUM_LOSS_MAX_WAIT_MS = 10_000L;

    private final boolean waited;
    private long readyAtMs;
    private int presses;

    /** @param waitMs how long the screen makes the player wait, counted from {@code nowMs} */
    ConfirmCountdown(long nowMs, long waitMs) {
        this.waited = waitMs > 0L;
        this.readyAtMs = nowMs + waitMs;
    }

    /**
     * How long "Step off and die" waits: the longer the run, the more a misclick costs.
     *
     * @param countdownsOn the player's Confirm Countdowns setting; off means never a wait
     * @param aliveSec     seconds alive this run, negative when unknown (the shortest wait then applies)
     */
    static long stepOffWaitMs(boolean countdownsOn, long aliveSec) {
        if (!countdownsOn) return 0L;
        if (aliveSec < 0L) return STEP_OFF_WAIT_MS;
        if (aliveSec < SHORT_RUN_SEC) return 0L;
        if (aliveSec < LONG_RUN_SEC) return STEP_OFF_WAIT_MS;
        return aliveSec < VERY_LONG_RUN_SEC ? STEP_OFF_LONG_WAIT_MS : STEP_OFF_VERY_LONG_WAIT_MS;
    }

    /** How long "Lose it all" waits when it is not judged by what is lost. */
    static long newRunWaitMs(boolean countdownsOn) {
        return countdownsOn ? NEW_RUN_WAIT_MS : 0L;
    }

    /**
     * How long leaving the tribute room waits: the more is lost next to what is kept, the longer. Up to 5%
     * of it none, then 3 seconds to 15%, 5 to 30%, 7 to 100%, 10 below 500% and 20 from there. A loss
     * under {@link #SMALL_LOSS_VALUE} never waits longer than {@link #SMALL_LOSS_MAX_WAIT_MS}, nor one under
     * {@link #MEDIUM_LOSS_VALUE} longer than {@link #MEDIUM_LOSS_MAX_WAIT_MS}.
     *
     * @param countdownsOn the player's Confirm Countdowns setting; off means never a wait
     * @param lost         worth of everything about to be lost, in sixteenths of an emerald
     * @param kept         worth of what stays in the Dungeon Chest and the Tribute Chest, the same way
     */
    static long tributeLeaveWaitMs(boolean countdownsOn, long lost, long kept) {
        if (!countdownsOn) return 0L;
        long wait = waitByShareLost(lost, kept);
        if (lost < SMALL_LOSS_VALUE) return Math.min(wait, SMALL_LOSS_MAX_WAIT_MS);
        return lost < MEDIUM_LOSS_VALUE ? Math.min(wait, MEDIUM_LOSS_MAX_WAIT_MS) : wait;
    }

    private static long waitByShareLost(long lost, long kept) {
        if (kept <= 0L) return lost < TRIFLE_VALUE ? 0L : 20_000L;
        double percent = 100.0 * lost / kept;
        if (percent <= 5) return 0L;
        if (percent <= 15) return 3_000L;
        if (percent <= 30) return 5_000L;
        if (percent <= 100) return 7_000L;
        return percent < 500 ? 10_000L : 20_000L;
    }

    /** Whether the screen opened with a wait at all, run out since or not. */
    boolean hadWait() {
        return waited;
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
