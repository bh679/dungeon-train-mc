package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import games.brennan.dungeontrain.narrative.SharedBookSelector.PlayerContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyLootTest {

    private static ReplyBooks.ReplyBook reply(int id, boolean kidSafe) {
        PoolBook b = new PoolBook(id, "Re:\"X\"", "Alex", List.of("Steve,\nhi"), "en_us", 1, kidSafe, false,
                null, false, 0, 0);
        return new ReplyBooks.ReplyBook(b, 1, 1, "X", 0L);
    }

    private static PlayerContext ctx(Set<Integer> read, boolean kid) {
        return new PlayerContext("en_us", read::contains, id -> false, id -> 0, 0, 10, kid, false, b -> false);
    }

    /** A seed that lands inside the reply share, found by search so the test doesn't pin the mix. */
    private static long hittingSeed(List<ReplyBooks.ReplyBook> unlocked, PlayerContext c) {
        for (long s = 0; s < 1000; s++) {
            if (ReplyLoot.pick(unlocked, c, s).isPresent()) return s;
        }
        throw new AssertionError("no seed served a reply");
    }

    @Test
    void servesTheOldestUnreadUnlockedReply() {
        List<ReplyBooks.ReplyBook> unlocked = List.of(reply(10, true), reply(11, true));
        PlayerContext c = ctx(Set.of(10), false);
        Optional<PoolBook> got = ReplyLoot.pick(unlocked, c, hittingSeed(unlocked, c));
        assertEquals(11, got.orElseThrow().id());
    }

    @Test
    void nothingUnlockedNothingServed() {
        for (long s = 0; s < 50; s++) {
            assertTrue(ReplyLoot.pick(List.of(), ctx(Set.of(), false), s).isEmpty());
        }
    }

    @Test
    void kidModeSkipsUnjudgedReplies() {
        List<ReplyBooks.ReplyBook> unlocked = List.of(reply(10, false));
        for (long s = 0; s < 200; s++) {
            assertTrue(ReplyLoot.pick(unlocked, ctx(Set.of(), true), s).isEmpty());
        }
    }

    @Test
    void onlyAShareOfPickupsServeReplies() {
        List<ReplyBooks.ReplyBook> unlocked = List.of(reply(10, true));
        int hits = 0;
        for (long s = 0; s < 2000; s++) {
            if (ReplyLoot.pick(unlocked, ctx(Set.of(), false), s).isPresent()) hits++;
        }
        assertTrue(hits > 800 && hits < 1200, "hits=" + hits);
    }
}
