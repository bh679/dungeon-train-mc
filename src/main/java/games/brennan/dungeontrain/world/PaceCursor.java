package games.brennan.dungeontrain.world;

/**
 * A round-robin walk over a level's chunk keys that carries on where the previous tick stopped.
 *
 * <p>Vanilla's incremental saver starts at the front of the chunk map every tick, so when it only gets
 * through a few chunks a tick, the ones at the back are never reached. This walks a snapshot of the keys
 * to the end before taking a new one, so every chunk gets its turn. Level-free so it is unit-testable.</p>
 */
final class PaceCursor {

    private long[] keys = new long[0];
    private int index;
    /** Server tick of the last {@link #reset}, so a finished pass waits before the next snapshot. */
    long lastResetTick = Long.MIN_VALUE / 2;

    boolean hasNext() {
        return index < keys.length;
    }

    long peek() {
        return keys[index];
    }

    void advance() {
        index++;
    }

    long next() {
        return keys[index++];
    }

    /** Starts a new pass over {@code snapshot}, taken at server tick {@code tick}. */
    void reset(long[] snapshot, long tick) {
        keys = snapshot;
        index = 0;
        lastResetTick = tick;
    }

    int remaining() {
        return keys.length - index;
    }
}
