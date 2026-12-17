package games.brennan.dungeontrain.train;

/**
 * When a shared build's waiting changes go up. Every upload is preceded by a save of the players
 * ({@code SaveBeforeUpload}), so ordinary edits wait and travel together.
 */
public final class UploadTiming {

    /** Longest an ordinary change waits, and the gap before a failed upload is tried again. */
    public static final long HOLD_MS = 30_000L;

    static final long SOON_MS = 1_000L;

    private static final long NOTHING = -1L;

    private volatile long waitingSince = NOTHING;
    private volatile boolean now;
    private volatile boolean saved;

    /** Something changed: the hold runs from the first change still waiting. */
    public void changed(long nowMs) {
        if (waitingSince == NOTHING) waitingSince = nowMs;
    }

    /** What is waiting goes with the next flush. */
    public void sendNow() { now = true; }

    /** A player was saved, so the relay's copy has to catch up. */
    public void playerSaved() { saved = true; }

    /** Whether a player was saved and the relay not told yet. */
    public boolean isSaved() { return saved; }

    /** Whether a player was saved since the last call. */
    public boolean takeSaved() {
        boolean was = saved;
        saved = false;
        return was;
    }

    /** Whether waiting changes go now. */
    public boolean due(long nowMs, boolean playerSaved) {
        long since = waitingSince;
        return now || playerSaved || since == NOTHING || nowMs < since || nowMs - since >= HOLD_MS;
    }

    /** The waiting changes were taken for an upload. */
    public void sent() {
        now = false;
        waitingSince = NOTHING;
    }

    /** The upload cannot go now: start the hold over, whatever was urgent. */
    public void startOver(long nowMs) {
        sent();
        retryLater(nowMs);
    }

    /** Another upload is still on its way and this has to follow it: go {@link #SOON_MS} from now. */
    public void soon(long nowMs) { waitingSince = nowMs - HOLD_MS + SOON_MS; }

    /** The upload did not happen: wait out the hold before trying again. */
    public void retryLater(long nowMs) { waitingSince = nowMs; }
}
