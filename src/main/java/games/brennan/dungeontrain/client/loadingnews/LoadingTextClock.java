package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.client.LoadingSequenceProgress;
import games.brennan.dungeontrain.config.ClientDisplayConfig;

/**
 * The clock the loading screen's stories and updates are read on: real loading time run at the player's
 * <b>Loading Text Speed</b>. Lines keep their normal lengths, so a new speed takes over from the point
 * the reader has reached instead of moving them to another line. Render thread only.
 */
public final class LoadingTextClock {

    private static final LoadingTextClock SHARED = new LoadingTextClock();

    /** Where the speed last changed, in real and in text time. */
    private long changedAtRealMs;
    private long changedAtTextMs;
    /** The speed since then, or 0 before the first reading. */
    private int percent;

    LoadingTextClock() {}

    /** Text time since this login's loading began. */
    public static long nowMs() {
        return SHARED.at(LoadingSequenceProgress.animNanos() / 1_000_000L,
                ClientDisplayConfig.getLoadingTextSpeedPercent());
    }

    /** Back to zero, with the loading clock itself. */
    public static void restart() {
        SHARED.clear();
    }

    /** Text time at {@code realMs}, playing at {@code speedPercent} from here on. */
    long at(long realMs, int speedPercent) {
        if (percent == 0) percent = speedPercent;
        long textMs = changedAtTextMs + (realMs - changedAtRealMs) * percent / 100L;
        if (speedPercent != percent) {
            changedAtRealMs = realMs;
            changedAtTextMs = textMs;
            percent = speedPercent;
        }
        return textMs;
    }

    void clear() {
        changedAtRealMs = 0L;
        changedAtTextMs = 0L;
        percent = 0;
    }
}
