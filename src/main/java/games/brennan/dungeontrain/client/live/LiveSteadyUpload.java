package games.brennan.dungeontrain.client.live;

import org.jetbrains.annotations.Nullable;

/**
 * Whether one stream holds a constant bitrate: the player's switch is on and the stream goes to Kick, the only
 * platform that asks for it. The relay says whether Kick gets this stream on the claim and on every heartbeat
 * ({@code outputs.kick}: paused while our Kick push is off, or for a streamer who keeps Kick off). A change
 * during the stream swaps the encoder only once it has held for {@link #SETTLE_MS}, so a push that restarts
 * does not cost the viewers a break.
 */
final class LiveSteadyUpload {

    static final long SETTLE_MS = 60_000L;

    private final boolean switchedOn;
    private boolean toKick;
    /** Since when the relay's word has differed from what the encoder does; −1 while they agree. */
    private long changedSinceMs = -1;

    /** {@code kickPaused}: the claim's word. An older relay says nothing, which reads as not paused. */
    LiveSteadyUpload(boolean switchedOn, boolean kickPaused) {
        this.switchedOn = switchedOn;
        this.toKick = !kickPaused;
    }

    boolean wanted() {
        return switchedOn && toKick;
    }

    /**
     * Whether to swap the encoder now, to one that does {@link #wanted}. {@code kickPaused}: the newest
     * heartbeat's word, null until one says. {@code current}: what the running encoder was asked for.
     */
    boolean shouldSwitch(@Nullable Boolean kickPaused, boolean current, long nowMs) {
        if (kickPaused != null) toKick = !kickPaused;
        if (wanted() == current) {
            changedSinceMs = -1;
            return false;
        }
        if (changedSinceMs < 0) changedSinceMs = nowMs;
        if (nowMs - changedSinceMs < SETTLE_MS) return false;
        changedSinceMs = -1;
        return true;
    }
}
