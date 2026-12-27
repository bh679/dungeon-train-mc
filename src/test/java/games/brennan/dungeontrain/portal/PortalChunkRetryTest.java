package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bug this guards (report 43EZ5BVN): a chunk dimension that found no ground looked in the same
 * places again every tick, and its carriage never connected.
 */
class PortalChunkRetryTest {

    private static final String ROOM = "chunk_3x3_end_better";

    @Test
    @DisplayName("A pair in play starts at the roll it always had")
    void firstRunIsRollZero() {
        assertEquals(0, PortalChunkRetry.fresh(ROOM).roll(0));
        assertFalse(PortalChunkRetry.fresh(ROOM).exhausted());
    }

    @Test
    @DisplayName("Every failure moves on to a roll not tried before, then it gives up")
    void failuresWalkThroughNewRollsThenStop() {
        PortalChunkRetry retry = PortalChunkRetry.fresh(ROOM);
        Set<Integer> tried = new HashSet<>();
        int runs = 0;
        while (!retry.exhausted()) {
            assertTrue(tried.add(retry.roll(0)), "roll tried twice: " + retry.roll(0));
            retry = retry.afterFailure();
            runs++;
            assertTrue(runs <= PortalChunkRetry.MAX_ATTEMPTS, "never gives up");
        }
        assertEquals(PortalChunkRetry.MAX_ATTEMPTS, runs);
        assertEquals(retry, retry.afterFailure());
    }

    @Test
    @DisplayName("A reseed never lands on a roll the last one could have tried")
    void reseedsDoNotOverlap() {
        Set<Integer> rolls = new HashSet<>();
        for (int reseeds = 0; reseeds < 3; reseeds++) {
            PortalChunkRetry retry = PortalChunkRetry.fresh(ROOM);
            while (!retry.exhausted()) {
                assertTrue(rolls.add(retry.roll(reseeds)));
                retry = retry.afterFailure();
            }
        }
        assertEquals(3 * PortalChunkRetry.MAX_ATTEMPTS, rolls.size());
    }

    @Test
    @DisplayName("One room's failures are not another's under the same key")
    void keyedToTheRoom() {
        PortalChunkRetry retry = PortalChunkRetry.fresh(ROOM);
        assertTrue(retry.isFor(ROOM));
        assertFalse(retry.isFor("chunk_3x3_nether"));
        assertTrue(PortalChunkRetry.fresh(null).isFor(null));
    }
}
