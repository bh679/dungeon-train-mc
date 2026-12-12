package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreloadBookTest {

    private final UUID trader = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final PreloadBook.Key key = new PreloadBook.Key(trader, player);

    @Test
    void readOnceWhileFreshAndOneAtATime() {
        PreloadBook<String> book = new PreloadBook<>();
        assertTrue(book.due(key, 0));
        book.begin(key);
        assertFalse(book.due(key, 1), "a read already out");
        book.finish(key, "rows", 10);
        assertFalse(book.due(key, 10 + PreloadBook.FRESH_TICKS - 1));
        assertTrue(book.due(key, 10 + PreloadBook.FRESH_TICKS));
    }

    @Test
    void failedReadKeepsNothingAndMayReadAgain() {
        PreloadBook<String> book = new PreloadBook<>();
        book.begin(key);
        book.finish(key, null, 5);
        assertEquals(0, book.size());
        assertTrue(book.due(key, 6));
    }

    @Test
    void takeHandsOverOnceAndNotWhenTooOld() {
        PreloadBook<String> book = new PreloadBook<>();
        book.put(key, "rows", 0);
        assertEquals("rows", book.take(key, 1));
        assertNull(book.take(key, 2));
        book.put(key, "rows", 0);
        assertNull(book.take(key, PreloadBook.USABLE_TICKS + 1));
    }

    @Test
    void perPlayer() {
        PreloadBook<String> book = new PreloadBook<>();
        book.put(key, "mine", 0);
        assertNull(book.take(new PreloadBook.Key(trader, UUID.randomUUID()), 1));
    }

    @Test
    void goneTraderOrPlayerDropsReadsStillOut() {
        PreloadBook<String> book = new PreloadBook<>();
        book.begin(key);
        book.forgetTrader(trader);
        book.finish(key, "late", 3);
        assertEquals(0, book.size());

        book.begin(key);
        book.forgetPlayer(player);
        book.finish(key, "late", 3);
        assertEquals(0, book.size());
        assertTrue(book.due(key, 4));
    }
}
