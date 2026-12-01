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

/** {@link BrokerBrowse}: each broker shows LIMIT (8) of the shared pool, their own 8. */
final class BrokerBrowseTest {

    private record Listing(String id, UUID seller) {}

    private static final UUID VIEWER = new UUID(1, 1);

    private static List<Listing> pool(int n, int viewersOwn) {
        List<Listing> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Listing(String.format("%024x", 0xA11CEL * 7919 + i), i < viewersOwn ? VIEWER : new UUID(2, i)));
        }
        return out;
    }

    private static List<Listing> pick(List<Listing> open, long seed) {
        return BrokerBrowse.pick(open, Listing::id, l -> l.seller().equals(VIEWER), seed);
    }

    @Test
    @DisplayName("the same broker shows the same 8, in any input order")
    void stable() {
        List<Listing> open = pool(60, 0);
        List<Listing> reversed = new ArrayList<>(open);
        java.util.Collections.reverse(reversed);
        assertEquals(BrokerBrowse.LIMIT, pick(open, 5L).size());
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
    @DisplayName("a sold listing is replaced and the other seven stay")
    void refill() {
        List<Listing> open = new ArrayList<>(pool(60, 0));
        List<Listing> before = pick(open, 9L);
        Listing sold = before.get(3);
        open.remove(sold);
        List<Listing> after = pick(open, 9L);
        assertEquals(BrokerBrowse.LIMIT, after.size());
        assertFalse(after.contains(sold));
        List<Listing> kept = new ArrayList<>(before);
        kept.remove(sold);
        assertTrue(after.containsAll(kept));
    }

    @Test
    @DisplayName("works on a bare id list, as the market's openListingIds returns")
    void bareIds() {
        List<String> ids = pool(40, 0).stream().map(Listing::id).toList();
        List<String> shown = BrokerBrowse.pick(ids, java.util.function.Function.identity(), id -> false, 3L);
        assertEquals(BrokerBrowse.LIMIT, shown.size());
        assertEquals(shown, BrokerBrowse.pick(ids, java.util.function.Function.identity(), id -> false, 3L));
    }

    @Test
    @DisplayName("the id hash is fixed, so a broker's picks survive a restart")
    void stableHash() {
        assertEquals(0xaf63dc4c8601ec8cL, BrokerBrowse.fnv1a64("a"));
    }

    @Test
    @DisplayName("fewer than LIMIT open listings shows them all; none shows none")
    void small() {
        assertEquals(4, pick(pool(4, 0), 1L).size());
        assertTrue(pick(List.of(), 1L).isEmpty());
    }
}
