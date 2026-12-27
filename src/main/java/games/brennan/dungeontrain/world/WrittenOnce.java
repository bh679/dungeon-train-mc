package games.brennan.dungeontrain.world;

import java.lang.ref.WeakReference;
import java.util.function.Supplier;

/**
 * Remembers the last thing a file was seen to take, so the very same thing is not written a second time.
 *
 * <p>"The same" is the same instance, never an equal one: the caller hands in an object that is made anew
 * whenever what it stands for is taken again (a player's saved data). Held weakly, so remembering it keeps
 * nothing alive. One thread at a time.</p>
 *
 * @param <T> what is written
 */
final class WrittenOnce<T> {

    /** How a write ended. */
    enum Result {
        /** It went through and the file was seen to change: remembered. */
        SEEN(true),
        /** It went through as far as can be told, but the file did not look any different: not remembered. */
        UNSEEN(true),
        /** It did not go through. */
        FAILED(false);

        private final boolean ok;

        Result(boolean ok) {
            this.ok = ok;
        }
    }

    private WeakReference<T> last = new WeakReference<>(null);

    /**
     * Run {@code write} unless {@code what} is the instance last remembered. {@code null} is never remembered,
     * so it is always written.
     *
     * @return true when {@code what} is on disk as far as can be told: skipped as already there, or written
     */
    boolean write(T what, Supplier<Result> write) {
        if (what != null && last.get() == what) return true;
        // Whatever comes of this write, the file may no longer hold the one before.
        last = new WeakReference<>(null);
        Result result = write.get();
        if (result == Result.SEEN && what != null) last = new WeakReference<>(what);
        return result.ok;
    }

    /** Whether {@code what} would be skipped. */
    boolean holds(T what) {
        return what != null && last.get() == what;
    }
}
