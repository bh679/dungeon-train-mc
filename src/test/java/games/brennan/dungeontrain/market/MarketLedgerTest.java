package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketLedgerTest {

    @Test
    void counterIsSavedOnEveryBumpAndSurvivesReload(@TempDir Path dir) {
        MarketLedger a = MarketLedger.load(dir);
        assertEquals(1, a.next());
        assertEquals(2, a.next());
        MarketLedger b = MarketLedger.load(dir);
        assertEquals(a.worldId(), b.worldId());
        assertEquals(2, b.counter(), "a crash right after a bump must not roll the counter back");
        assertEquals(3, b.next());
    }

    @Test
    void closedStaysClosed(@TempDir Path dir) {
        MarketLedger a = MarketLedger.load(dir);
        a.markClosed();
        assertEquals(-1, a.next());
        assertTrue(MarketLedger.load(dir).isClosed());
    }

    @Test
    void aCopiedOlderLedgerIsBehind(@TempDir Path dir, @TempDir Path backup) throws Exception {
        MarketLedger live = MarketLedger.load(dir);
        live.next();
        Files.copy(dir.resolve(MarketLedger.FILE), backup.resolve(MarketLedger.FILE));
        live.next();
        live.next();
        MarketLedger restored = MarketLedger.load(backup);
        assertEquals(live.worldId(), restored.worldId(), "a backup keeps the world id");
        assertTrue(restored.counter() < live.counter(), "and its counter is behind: the relay closes it");
    }

    @Test
    void unreadableLedgerClosesTheMarketRatherThanStartingOver(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(MarketLedger.FILE), "{not json");
        MarketLedger l = MarketLedger.load(dir);
        assertTrue(l.isClosed());
        assertEquals(-1, l.next());
    }

    @Test
    void freshWorldGetsARandomId(@TempDir Path a, @TempDir Path b) {
        String x = MarketLedger.load(a).worldId();
        assertTrue(x.matches("[0-9a-f]{32}"));
        assertFalse(x.equals(MarketLedger.load(b).worldId()));
    }
}
