package games.brennan.dungeontrain.narrative;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The running count must always agree with walking every shelf, which is what it replaces. */
class ShownBooksTest {

    @Test
    @DisplayName("A book on two shelves is still showing when one of them goes")
    void sharedBook() {
        ShownBooks<String> shown = new ShownBooks<>();
        shown.put("a", Set.of(1, 2));
        shown.put("b", Set.of(2, 3));
        shown.remove("a");
        assertFalse(shown.contains(1));
        assertTrue(shown.contains(2));
        shown.remove("b");
        assertFalse(shown.contains(2));
        assertEquals(List.of(), shown.shelves());
    }

    @Test
    @DisplayName("Repeating or removing twice changes nothing")
    void repeats() {
        ShownBooks<String> shown = new ShownBooks<>();
        shown.put("a", Set.of(1));
        shown.put("a", Set.of(1));
        shown.remove("a");
        shown.remove("a");
        assertFalse(shown.contains(1));
    }

    @Test
    @DisplayName("A set changed after it was handed over does not change the count")
    void copiesTheSet() {
        ShownBooks<String> shown = new ShownBooks<>();
        Set<Integer> ids = new HashSet<>(Set.of(1));
        shown.put("a", ids);
        ids.add(2);
        assertFalse(shown.contains(2));
        shown.put("a", ids);
        assertTrue(shown.contains(2));
    }

    @Test
    @DisplayName("Thousands of random changes agree with a full recount")
    void agreesWithFullRecount() {
        Random random = new Random(42);
        ShownBooks<Integer> shown = new ShownBooks<>();
        Map<Integer, Set<Integer>> truth = new HashMap<>();
        for (int step = 0; step < 5_000; step++) {
            int shelf = random.nextInt(40);
            Set<Integer> ids = new HashSet<>();
            for (int n = random.nextInt(7); n > 0; n--) ids.add(random.nextInt(60));
            if (random.nextInt(4) == 0) {
                shown.remove(shelf);
                truth.remove(shelf);
            } else {
                shown.put(shelf, ids);
                if (ids.isEmpty()) truth.remove(shelf);
                else truth.put(shelf, ids);
            }
            for (int id = 0; id < 60; id++) {
                int book = id;
                assertEquals(truth.values().stream().anyMatch(s -> s.contains(book)), shown.contains(id),
                        "book " + id + " at step " + step);
            }
            assertEquals(truth.keySet(), Set.copyOf(shown.shelves()));
        }
    }
}
