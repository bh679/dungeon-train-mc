package games.brennan.dungeontrain.client.constellation;

/**
 * Eating a cosmic apple that opens the sky opens the crack as it is eaten: from the first bite, fully
 * open on the last ({@link ConstellationCrack.Opening#openTo}). Stop eating early and the crack closes
 * again; finish and it is held open for {@link #HANDOVER_TICKS}, and the player's gaze
 * ({@link ConstellationGaze}) keeps it open from then on ({@link #takeFinished}).
 *
 * <p>Fed once a client tick with the use in progress; pure state, unit-tested. The server finishes
 * the eat and tells the client ({@link #finished}); a use that ended with at most one tick left also
 * counts as finished, in case that word is missed.</p>
 */
final class ConstellationEating {

    /** How long a finished eat holds the crack open at full size, in client ticks. */
    static final int HANDOVER_TICKS = 10;

    private boolean eating;
    private int remaining;
    private int duration = 1;
    private int hold;
    private boolean justFinished;

    /**
     * One client tick. {@code skyApple}: the player is eating a cosmic apple that opens the sky right
     * now; {@code remainingTicks} and {@code durationTicks}: that use's ticks left and its full length.
     */
    void tick(boolean skyApple, int remainingTicks, int durationTicks) {
        if (skyApple) {
            eating = true;
            remaining = remainingTicks;
            duration = Math.max(1, durationTicks);
            hold = 0;
            return;
        }
        if (eating) {
            eating = false;
            hold = remaining <= 1 ? HANDOVER_TICKS : 0;
            if (hold > 0) justFinished = true;
        } else if (hold > 0) {
            hold--;
        }
    }

    /**
     * The eat finished (the server's word, {@code LivingEntityUseItemEvent.Finish} on the client): hold
     * the crack open. Only after a sky apple was being eaten.
     */
    void finished() {
        if (!eating && hold == 0) return;
        if (eating) justFinished = true;
        eating = false;
        hold = HANDOVER_TICKS;
    }

    /** Did an eat finish since the last ask? True once per eaten apple. */
    boolean takeFinished() {
        boolean was = justFinished;
        justFinished = false;
        return was;
    }

    /** Is eating holding the crack open (still eating, or just finished)? */
    boolean active() {
        return eating || hold > 0;
    }

    /** How far through the eat, 0..1, between ticks by {@code partial}; 1 once finished. */
    float progress(float partial) {
        if (!eating) return hold > 0 ? 1f : 0f;
        float done = duration - remaining + Math.max(0f, Math.min(1f, partial));
        return Math.max(0f, Math.min(1f, done / duration));
    }

    /** Leaving a world. */
    void reset() {
        eating = false;
        hold = 0;
        justFinished = false;
    }
}
