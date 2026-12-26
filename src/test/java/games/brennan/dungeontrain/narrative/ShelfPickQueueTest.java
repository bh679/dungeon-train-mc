package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.ShelfPickQueue.Waiting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Order, time limit, retries and giving up, on a clock that moves one step per shelf tried. */
class ShelfPickQueueTest {

    private final ShelfPickQueue<String> queue = new ShelfPickQueue<>();
    private final List<String> tried = new ArrayList<>();
    private long now = 0;

    /** One tick with time for {@code shelves} shelves; {@code finished} is what each try answers. */
    private List<String> tick(int shelves, boolean finished) {
        tried.clear();
        queue.run((shelf, repick) -> {
            tried.add(shelf + (repick ? "+repick" : ""));
            now++;
            return finished;
        }, () -> now, now + shelves);
        return List.copyOf(tried);
    }

    @Test
    @DisplayName("Shelves are filled in the order they asked, as many as the tick has time for")
    void orderAndBudget() {
        for (String shelf : List.of("a", "b", "c", "d", "e")) queue.request(shelf, false);
        assertEquals(List.of("a", "b"), tick(2, true));
        assertEquals(List.of("c", "d"), tick(2, true));
        assertEquals(List.of("e"), tick(2, true));
        assertEquals(List.of(), tick(2, true));
    }

    @Test
    @DisplayName("One shelf is tried even with no time at all")
    void alwaysOne() {
        queue.request("a", false);
        queue.request("b", false);
        assertEquals(List.of("a"), tick(0, true));
        assertEquals(List.of("b"), tick(0, true));
    }

    @Test
    @DisplayName("An unfinished shelf rests until woken, then goes behind the ones in line")
    void restingShelfDoesNotBlock() {
        queue.request("stuck", false);
        assertEquals(List.of("stuck"), tick(9, false));
        assertEquals(List.of(), tick(9, false));
        queue.request("a", false);
        queue.request("b", false);
        assertEquals(List.of("a"), tick(1, true));
        queue.wakeResting();
        assertEquals(List.of("b", "stuck"), tick(9, true));
    }

    @Test
    @DisplayName("A shelf is given up on after its last try, and waiting in line is not a try")
    void givesUp() {
        queue.request("a", false);
        for (int i = 0; i < ShelfPickQueue.MAX_TRIES; i++) {
            queue.wakeResting();
            queue.wakeResting();
            assertEquals(List.of("a"), tick(1, false), "try " + i);
        }
        queue.wakeResting();
        assertEquals(List.of(), tick(1, false));
    }

    @Test
    @DisplayName("A re-pick survives a plain request, in line or resting, and a shelf is tried once")
    void repickSticks() {
        queue.request("a", true);
        queue.request("a", false);
        assertEquals(List.of("a+repick"), tick(9, false));
        queue.request("a", false);
        assertEquals(List.of("a+repick"), tick(9, true));
        assertEquals(List.of(), tick(9, true));
    }

    @Test
    @DisplayName("A new request starts the tries again")
    void requestResetsTries() {
        Waiting waited = new Waiting(false, 0).anotherTry().anotherTry();
        assertEquals(2, waited.tries());
        assertEquals(0, waited.merge(false).tries());
        assertTrue(waited.merge(true).repick());
        assertFalse(waited.merge(false).repick());
    }

    @Test
    @DisplayName("Clearing forgets shelves in line, resting and just asked for")
    void clears() {
        queue.request("resting", false);
        tick(9, false);
        queue.request("asked", false);
        queue.clear();
        queue.wakeResting();
        assertEquals(List.of(), tick(9, true));
    }
}
