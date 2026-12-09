package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a send answers when the ledger can't hand out a counter. Nothing here reaches the network. */
class MarketClientLedgerTest {

    @Test
    void aClosedWorldRefusesForGood(@TempDir Path dir) throws Exception {
        MarketLedger l = MarketLedger.load(dir);
        l.markClosed();
        MarketClient c = new MarketClient(() -> "http://127.0.0.1:9", l);
        try {
            MarketClient.Reply r = c.mutate("/market/list", new JsonObject()).get();
            assertTrue(r.worldClosed());
            assertFalse(r.retryable());
        } finally {
            c.shutdown();
        }
    }

    @Test
    void aSendQueuedAsTheMarketStopsIsKeptNotRefunded(@TempDir Path dir) throws Exception {
        MarketLedger l = MarketLedger.load(dir);
        l.close(Duration.ofSeconds(1)); // the market stopped with this send still queued
        MarketClient c = new MarketClient(() -> "http://127.0.0.1:9", l);
        try {
            MarketClient.Reply r = c.mutate("/market/list", new JsonObject()).get();
            assertFalse(r.worldClosed(), "the world isn't closed, only this ledger instance");
            assertTrue(r.retryable(), "so the escrow is kept and sent again, never refunded");
        } finally {
            c.shutdown();
        }
    }
}
