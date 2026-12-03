package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.SharedBookPool;
import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyBooksLruTest {

    private static ReplyBooks.ReplyBook reply(int id) {
        PoolBook b = new PoolBook(id, "t", "a", List.of("p"), "en", 0, true, false,
            SharedBookPool.STATUS_UNKNOWN, false, 0, 0);
        return new ReplyBooks.ReplyBook(b, 1, 1, "root", 0L);
    }

    @AfterEach
    void clear() {
        ReplyBooks.clear();
    }

    @Test
    void aFullTableDropsItsOldestNotEverything() {
        List<ReplyBooks.ReplyBook> batch = new ArrayList<>();
        for (int i = 1; i <= ReplyBooks.MAX_KNOWN; i++) batch.add(reply(i));
        ReplyBooks.remember(batch);
        ReplyBooks.remember(List.of(reply(ReplyBooks.MAX_KNOWN + 1)));
        assertEquals(ReplyBooks.MAX_KNOWN, ReplyBooks.knownCount());
        assertFalse(ReplyBooks.isKnown(1), "the oldest went");
        assertTrue(ReplyBooks.isKnown(2));
        assertTrue(ReplyBooks.isKnown(ReplyBooks.MAX_KNOWN + 1));
    }

    @Test
    void readsTheNextCursorAndPeekDigest() {
        assertEquals(12, ReplyBooks.nextCursor("{\"books\":[],\"next\":12}"));
        assertEquals(0, ReplyBooks.nextCursor("{\"books\":[],\"next\":null}"), "the last page");
        assertEquals(0, ReplyBooks.nextCursor("{\"books\":[]}"), "an older relay");
        assertEquals(0, ReplyBooks.nextCursor("nope"));
        assertEquals("abcd", ReplyBooks.digest("{\"count\":2,\"newest\":9,\"digest\":\"abcd\"}"));
        assertEquals(null, ReplyBooks.digest("{\"count\":2}"));
    }

    @Test
    void heldSetDropsOldestPastItsCap() {
        Set<Integer> s = new java.util.LinkedHashSet<>();
        for (int i = 1; i <= 5; i++) ReplyMail.addHeld(s, i, 3);
        assertEquals(List.of(3, 4, 5), new ArrayList<>(s));
        assertFalse(ReplyMail.addHeld(s, 4, 3), "already held");
    }
}
