package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.PoolLease;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A lease can be listed as shown while it waits in a buffer, so the poll has to check again. */
class BufferedLeasesTest {

    private final List<Integer> handedBack = new ArrayList<>();

    private static Queue<PoolLease> queue(int... ids) {
        Queue<PoolLease> q = new ArrayDeque<>();
        for (int id : ids) {
            q.add(new PoolLease(id, "tok" + id, "BLOB", 9, 7, 7, 0, List.of(), "author" + id,
                    SharedCarriageClient.Credits.EMPTY, SharedCarriageClient.Deaths.EMPTY));
        }
        return q;
    }

    private PoolLease poll(Queue<PoolLease> q, Integer... shown) {
        return BufferedLeases.pollUnshown(q, Set.of(shown), l -> handedBack.add(l.id()));
    }

    @Test
    void aBuildAlreadyShownIsHandedBackAndTheNextOneServed() {
        Queue<PoolLease> q = queue(1, 2, 3);
        assertEquals(2, poll(q, 1).id());
        assertEquals(List.of(1), handedBack);
        assertEquals(1, q.size(), "the rest stay buffered");
    }

    @Test
    void onlyShownBuildsLeftServesNothing() {
        Queue<PoolLease> q = queue(1, 2);
        assertNull(poll(q, 1, 2));
        assertEquals(List.of(1, 2), handedBack);
        assertTrue(q.isEmpty());
    }

    @Test
    void anUnshownBuildIsServedInOrder() {
        assertEquals(1, poll(queue(1, 2), 9).id());
        assertTrue(handedBack.isEmpty());
    }

    @Test
    void anEmptyOrMissingBufferServesNothing() {
        assertNull(poll(queue()));
        assertNull(poll(null));
    }
}
