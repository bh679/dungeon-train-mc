package games.brennan.dungeontrain.narrative;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;

/**
 * The bookshelves waiting for their books, worked through a little each tick.
 *
 * <p>First come, first served. A shelf that cannot be finished yet (no player, no pool) rests until the
 * next {@link #wakeResting}, so it never holds up the shelves behind it. {@link #request} may be called
 * from any thread; everything else is server thread only.</p>
 *
 * <p>{@code K} is the shelf; it is a type parameter so the rules can be tested without a level.</p>
 */
final class ShelfPickQueue<K> {

    /** Tries a shelf gets before it is given up on: five minutes, at one try per second. */
    static final int MAX_TRIES = 300;

    /** What a waiting shelf still needs. */
    record Waiting(boolean repick, int tries) {

        /** A new request merged into this one: a re-pick, once asked for, stays asked for. */
        Waiting merge(boolean alsoRepick) {
            return new Waiting(repick || alsoRepick, 0);
        }

        Waiting anotherTry() {
            return new Waiting(repick, tries + 1);
        }
    }

    /** One try at a shelf. */
    interface Filler<K> {
        /** Whether the shelf is finished with. */
        boolean fill(K shelf, boolean repick);
    }

    private record Request<K>(K shelf, boolean repick) {}

    private final Queue<Request<K>> requests = new ConcurrentLinkedQueue<>();
    private final Map<K, Waiting> ready = new LinkedHashMap<>();
    private final Map<K, Waiting> resting = new LinkedHashMap<>();

    /** Ask for {@code shelf}'s books. Safe from any thread. */
    void request(K shelf, boolean repick) {
        requests.add(new Request<>(shelf, repick));
    }

    /** Put every resting shelf back in line, behind the ones already there. */
    void wakeResting() {
        ready.putAll(resting);
        resting.clear();
    }

    /**
     * Try shelves in order until none are ready or {@code deadline} has passed. The clock is read after
     * each shelf, so one shelf is always tried and a shelf is never left half done.
     */
    void run(Filler<K> filler, LongSupplier clock, long deadline) {
        takeRequests();
        while (!ready.isEmpty()) {
            Iterator<Map.Entry<K, Waiting>> first = ready.entrySet().iterator();
            Map.Entry<K, Waiting> entry = first.next();
            K shelf = entry.getKey();
            Waiting waiting = entry.getValue();
            first.remove();
            if (!filler.fill(shelf, waiting.repick())) {
                Waiting tried = waiting.anotherTry();
                if (tried.tries() < MAX_TRIES) resting.put(shelf, tried);
            }
            if (clock.getAsLong() >= deadline) return;
        }
    }

    /** Requests join the back of the line; one for a shelf already waiting is merged where it stands. */
    private void takeRequests() {
        Request<K> request;
        while ((request = requests.poll()) != null) {
            boolean repick = request.repick();
            Waiting rested = resting.remove(request.shelf());
            Waiting fresh = rested == null ? new Waiting(repick, 0) : rested.merge(repick);
            ready.merge(request.shelf(), fresh, (old, now) -> old.merge(now.repick()));
        }
    }

    void clear() {
        requests.clear();
        ready.clear();
        resting.clear();
    }
}
