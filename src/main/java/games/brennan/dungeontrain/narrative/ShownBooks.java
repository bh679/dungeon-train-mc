package games.brennan.dungeontrain.narrative;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which community books the loaded bookshelves are showing, with a running count per book, so asking
 * about one book costs one lookup however many shelves are loaded.
 *
 * <p>A pick asks about every book in the pool, several times over. Walking every shelf for each question
 * stalled the server for seconds in a library room of 600 shelves.</p>
 *
 * <p>Server thread only. {@code K} is the shelf; it is a type parameter so the counting can be tested
 * without a level.</p>
 */
final class ShownBooks<K> {

    private final Map<K, Set<Integer>> byShelf = new HashMap<>();

    /** How many shelves show each book. A book on no shelf has no entry. */
    private final Map<Integer, Integer> shelvesShowing = new HashMap<>();

    /** Whether any shelf shows book {@code id}. */
    boolean contains(int id) {
        return shelvesShowing.containsKey(id);
    }

    /** Every book some shelf shows, as a read-only view. */
    Set<Integer> books() {
        return java.util.Collections.unmodifiableSet(shelvesShowing.keySet());
    }

    /** {@code shelf} now shows exactly {@code ids}; none at all forgets the shelf. */
    void put(K shelf, Set<Integer> ids) {
        Set<Integer> now = Set.copyOf(ids);
        Set<Integer> before = now.isEmpty() ? byShelf.remove(shelf) : byShelf.put(shelf, now);
        if (now.equals(before)) return;
        for (int id : now) shelvesShowing.merge(id, 1, Integer::sum);
        if (before == null) return;
        for (int id : before) shelvesShowing.computeIfPresent(id, (book, count) -> count > 1 ? count - 1 : null);
    }

    void remove(K shelf) {
        put(shelf, Set.of());
    }

    /** The shelves showing something right now, as a list that later changes do not touch. */
    List<K> shelves() {
        return List.copyOf(byShelf.keySet());
    }

    void clear() {
        byShelf.clear();
        shelvesShowing.clear();
    }
}
