package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import games.brennan.dungeontrain.narrative.SharedBookSelector.PlayerContext;
import games.brennan.dungeontrain.narrative.ShelfBookLoader.Waiting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two rules a chiseled bookshelf's early pick rests on.
 *
 * <p><b>Held back.</b> A book showing on a loaded shelf is handed to the selector as already served,
 * with no carriage of its own — exactly as {@link PendingBookPicker#pick} builds it. That has to keep
 * the book off every other shelf while anything else is left, and give it back once nothing is: a
 * shelf with a real repeat on it beats a shelf showing a built-in stand-in.</p>
 *
 * <p><b>Waiting.</b> A shelf asked to re-pick stays asked, however many plain fill requests follow in
 * the same tick; otherwise a reloaded shelf would keep its old books.</p>
 */
class ShelfBookLoaderTest {

    private static final String EN = "en_us";
    private static final int CARRIAGE = 40;

    private static PoolBook book(int id) {
        return new PoolBook(id, "title" + id, "author", List.of("p"), EN, 1, true, false,
                SharedBookPool.STATUS_UNKNOWN, false, 0, 0);
    }

    /** A player far down the train who has been served nothing; {@code heldBack} is what shelves show. */
    private static PlayerContext playerWith(IntPredicate heldBack) {
        return new PlayerContext(EN, id -> false, heldBack, id -> CARRIAGE, CARRIAGE, 10);
    }

    @Test
    @DisplayName("A book showing on a shelf is not picked for another slot")
    void heldBackBooksAreSkipped() {
        List<PoolBook> pool = List.of(book(1), book(2), book(3));
        Set<Integer> showing = new HashSet<>(Set.of(1, 2));
        for (long seed = 0; seed < 50; seed++) {
            assertEquals(3, SharedBookSelector.select(pool, playerWith(showing::contains), seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("Six slots filled one after another get six different books")
    void oneShelfNeverDoubles() {
        List<PoolBook> pool = List.of(book(1), book(2), book(3), book(4), book(5), book(6), book(7));
        Set<Integer> showing = new HashSet<>();
        for (int slot = 0; slot < 6; slot++) {
            int id = SharedBookSelector.select(pool, playerWith(showing::contains), 99L + slot).orElseThrow().id();
            assertTrue(showing.add(id), "slot " + slot + " repeated book " + id);
        }
    }

    @Test
    @DisplayName("Held back books stay held however far the player has travelled")
    void farBehindEscapeDoesNotFreeThem() {
        List<PoolBook> pool = List.of(book(1), book(2));
        // Carriage 40, repeat distance 10: a book really served at carriage 0 would be free again.
        PlayerContext ctx = playerWith(id -> id == 1);
        for (long seed = 0; seed < 50; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("When every book is showing somewhere, a shelf still gets a real book")
    void relaxesWhenNothingElseIsLeft() {
        List<PoolBook> pool = List.of(book(1), book(2));
        assertTrue(SharedBookSelector.select(pool, playerWith(id -> true), 5L).isPresent());
    }

    @Test
    @DisplayName("A re-pick request survives later fill requests")
    void repickSticks() {
        Waiting loaded = new Waiting(true, 0);
        assertTrue(loaded.merge(false).repick());
        assertTrue(new Waiting(false, 0).merge(true).repick());
        assertFalse(new Waiting(false, 0).merge(false).repick());
    }

    @Test
    @DisplayName("A new request starts the wait again; a pass counts one")
    void passesCount() {
        Waiting waited = new Waiting(false, 0).anotherPass().anotherPass();
        assertEquals(2, waited.passes());
        assertEquals(0, waited.merge(false).passes());
    }
}
