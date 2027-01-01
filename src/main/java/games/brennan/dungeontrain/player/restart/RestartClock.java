package games.brennan.dungeontrain.player.restart;

/**
 * How long a dead party waits for its host. Pure.
 *
 * @param since   the tick the wait now running began
 * @param hostBack whether the host is back from their death and able to choose
 */
public record RestartClock(int since, boolean hostBack) {

    /** Two minutes, as long as anyone gets to answer. */
    public static final int WAIT_TICKS = 20 * 120;

    public static RestartClock start(int now) {
        return new RestartClock(now, false);
    }

    /**
     * One check on. The time starts over when the host comes back, and stands still at its start while
     * they wait for answers ({@code asking}).
     */
    public RestartClock tick(boolean hostReady, boolean asking, int now) {
        return hostReady != hostBack || asking ? new RestartClock(now, hostReady) : this;
    }

    public boolean ranOut(int now) {
        return now - since >= WAIT_TICKS;
    }

    /** The host has had their time: everyone goes back to this train. */
    public boolean goesBack(int now) {
        return hostBack && ranOut(now);
    }

    /** The host is still away from the choice: guests need not wait any longer. */
    public boolean guestsMayGoBack(int now) {
        return !hostBack && ranOut(now);
    }

    public int secondsLeft(int now) {
        return Math.max(0, (since + WAIT_TICKS - now + 19) / 20);
    }
}
