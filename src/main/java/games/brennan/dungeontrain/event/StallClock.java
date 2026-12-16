package games.brennan.dungeontrain.event;

/**
 * How long the server thread has gone without getting anywhere, for {@link ServerStallWatchdog}.
 *
 * <p>Two counters say it got somewhere: the server's tick count, and the number of completed passes
 * of its main loop ({@code ServerLoopHeartbeatMixin}). The tick count alone is not enough. In a
 * singleplayer pause it stands still for as long as the player reads a book, while the loop keeps
 * turning and running queued chunk work. One sample landing in that work used to charge the whole
 * pause to it: a 22-day sweep of December 2026 found 49 of 62 {@code postProcessGeneration} dumps
 * were pauses, one of them logged as an 873-second stall. A thread that is really stuck completes
 * no pass, paused or not, so it still reads as a stall, and for its own length only.</p>
 *
 * <p>Owned by the watchdog thread; not thread-safe. Minecraft-free, unit-tested.</p>
 */
final class StallClock {

    private int lastTick = -1;
    private long lastLoops = -1;
    private long progressAt;
    private boolean paused;

    StallClock(long now) {
        this.progressAt = now;
    }

    /**
     * Whether the server moved on since the last {@link #restart}. {@code pausedNow} is remembered
     * until the next restart, so a stall that outlives its pause still says it began in one.
     */
    boolean movedOn(int tick, long loops, boolean pausedNow) {
        if (tick != lastTick || loops != lastLoops) return true;
        paused |= pausedNow;
        return false;
    }

    /** The server moved on: what follows is a new stretch. Call after reading the old one. */
    void restart(int tick, long loops, long now) {
        lastTick = tick;
        lastLoops = loops;
        progressAt = now;
        paused = false;
    }

    /** Milliseconds since the server last moved on. */
    long stalledMs(long now) {
        return now - progressAt;
    }

    /** The tick count when the current stretch began. */
    int tick() {
        return lastTick;
    }

    /** {@code " paused=true"} when the game was paused during this stretch, else empty. */
    String suffix() {
        return paused ? " paused=true" : "";
    }
}
