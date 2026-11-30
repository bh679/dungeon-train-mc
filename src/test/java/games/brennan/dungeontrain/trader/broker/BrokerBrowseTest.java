package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BrokerBrowse}: each broker shows 10 of the shared pool, his own 10. */
final class BrokerBrowseTest {

    private record Listing(UUID id, UUID seller) {}

    private static final UUID VIEWER = new UUID(1, 1);

    private static List<Listing> pool(int n, int viewersOwn) {
        List<Listing> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Listing(new UUID(42, i), i < viewersOwn ? VIEWER : new UUID(2, i)));
        }
        return out;
    }

    private static List<Listing> pick(List<Listing> open, long seed) {
        return BrokerBrowse.pick(open, Listing::id, l -> l.seller().equals(VIEWER), seed);
    }

    @Test
    @DisplayName("the same broker shows the same 10, in any input order")
    void stable() {
        List<Listing> open = pool(60, 0);
        List<Listing> reversed = new ArrayList<>(open);
        java.util.Collections.reverse(reversed);
        assertEquals(10, pick(open, 5L).size());
        assertEquals(pick(open, 5L), pick(reversed, 5L));
    }

    @Test
    @DisplayName("different brokers show different listings")
    void perBroker() {
        assertNotEquals(pick(pool(60, 0), 5L), pick(pool(60, 0), 6L));
    }

    @Test
    @DisplayName("never shows the viewer's own listings")
    void notOwn() {
        List<Listing> shown = pick(pool(30, 25), 5L);
        assertEquals(5, shown.size());
        assertTrue(shown.stream().noneMatch(l -> l.seller().equals(VIEWER)));
    }

    @Test
    @DisplayName("a sold listing is replaced and the other nine stay")
    void refill() {
        List<Listing> open = new ArrayList<>(pool(60, 0));
        List<Listing> before = pick(open, 9L);
        Listing sold = before.get(3);
        open.remove(sold);
        List<Listing> after = pick(open, 9L);
        assertEquals(10, after.size());
        assertFalse(after.contains(sold));
        List<Listing> kept = new ArrayList<>(before);
        kept.remove(sold);
        assertTrue(after.containsAll(kept));
    }

    @Test
    @DisplayName("fewer than 10 open listings shows them all; none shows none")
    void small() {
        assertEquals(4, pick(pool(4, 0), 1L).size());
        assertTrue(pick(List.of(), 1L).isEmpty());
    }
}
