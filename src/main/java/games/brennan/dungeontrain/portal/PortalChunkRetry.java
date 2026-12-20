package games.brennan.dungeontrain.portal;

import java.util.Objects;

/**
 * How far a chunk dimension pair has got through looking for ground: which run of candidate sites it
 * is on, and whether it has given up.
 *
 * <p>A sample judges a fixed run of sites picked from the seed, the pair and its roll, so asking again
 * at the same roll fails the same way every time. A pair used to do exactly that, once a tick, and its
 * carriage never got a room. Each failure now moves it on to sites it has not tried, and after
 * {@link #MAX_ATTEMPTS} runs it stops and the room stands as its plain template
 * ({@code PortalCarriageBuilder#planStructure}).</p>
 *
 * <p>Nothing here is saved: the walk starts at the first run and fails the same way again after a
 * restart, so it ends on the same ground. No Minecraft types, so it unit-tests without a bootstrap.</p>
 *
 * @param roomName  the room being sampled; a pair key can be asked for another room later
 * @param attempt   failed runs so far, which is also the run to sample next
 * @param exhausted every run failed: the room has no sample and none is coming
 */
record PortalChunkRetry(String roomName, int attempt, boolean exhausted) {

    /** Runs of sites a pair tries before its room stands as its plain template. */
    static final int MAX_ATTEMPTS = 6;

    PortalChunkRetry {
        roomName = Objects.toString(roomName, "");
    }

    static PortalChunkRetry fresh(String roomName) {
        return new PortalChunkRetry(roomName, 0, false);
    }

    /** Whether this is {@code room}'s progress rather than another room's under the same pair key. */
    boolean isFor(String room) {
        return roomName.equals(Objects.toString(room, ""));
    }

    /** One more run found nowhere to stand: on to the next, or done after the last. */
    PortalChunkRetry afterFailure() {
        if (exhausted) return this;
        int next = attempt + 1;
        return next < MAX_ATTEMPTS
            ? new PortalChunkRetry(roomName, next, false)
            : new PortalChunkRetry(roomName, attempt, true);
    }

    /**
     * The roll to sample at, for a pair reseeded {@code reseeds} times. A reseed steps past every run
     * the earlier one could have tried; a pair in play is never reseeded, so its first run is roll 0,
     * the one it always had.
     */
    int roll(int reseeds) {
        return reseeds * MAX_ATTEMPTS + attempt;
    }
}
