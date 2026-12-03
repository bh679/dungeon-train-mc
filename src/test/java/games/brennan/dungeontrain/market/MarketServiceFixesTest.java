package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure pieces of the market service fixes: ack confirmation, bounded queues, news, quotes, keys. */
class MarketServiceFixesTest {

    @AfterEach
    void clear() {
        MarketKeys.clear();
    }

    private static MarketClient.Reply ok(JsonObject o) {
        return new MarketClient.Reply(200, o);
    }

    @Test
    void anAckForgetsOnlyWhatTheRelayNamesDone() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("acked", 0);
        JsonArray done = new JsonArray();
        done.add("t1");
        done.add("never-sent");
        o.add("done", done);
        assertEquals(List.of("t1"), MarketDelivery.confirmed(ok(o), List.of("t1", "t2")),
            "t2 is still out with the relay: keep it; a token never sent is ignored");
    }

    @Test
    void aStaleAckThatAckedNothingForgetsNothing() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("acked", 0);
        o.add("done", new JsonArray());
        assertTrue(MarketDelivery.confirmed(ok(o), List.of("t1")).isEmpty());
        assertTrue(MarketDelivery.confirmed(new MarketClient.Reply(0, null), List.of("t1")).isEmpty());
    }

    @Test
    void anOlderRelayWithoutDoneConfirmsWhatItAcked() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        assertEquals(List.of("t1"), MarketDelivery.confirmed(ok(o), List.of("t1")));
    }

    @Test
    void aFullQueueAnswersUnreachableInsteadOfThrowing() throws Exception {
        ExecutorService pool = MarketClient.bounded("test-market", 1, 1);
        CountDownLatch hold = new CountDownLatch(1);
        try {
            CompletableFuture<MarketClient.Reply> busy = MarketClient.submit(pool, () -> {
                try {
                    hold.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new MarketClient.Reply(200, new JsonObject());
            });
            CompletableFuture<MarketClient.Reply> queued = MarketClient.submit(pool, () -> new MarketClient.Reply(200, new JsonObject()));
            Thread.sleep(50);
            CompletableFuture<MarketClient.Reply> rejected = MarketClient.submit(pool, () -> new MarketClient.Reply(200, new JsonObject()));
            assertTrue(rejected.isDone());
            assertEquals(0, rejected.get().status());
            assertTrue(rejected.get().retryable(), "escrowed items stay put and are retried");
            hold.countDown();
            assertEquals(200, busy.get(5, TimeUnit.SECONDS).status());
            assertEquals(200, queued.get(5, TimeUnit.SECONDS).status());
        } finally {
            hold.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void newsForAPlayerWhoLoggedOutIsDropped() {
        UUID id = UUID.randomUUID();
        JsonObject box = new JsonObject();
        JsonArray lots = new JsonArray();
        JsonObject lot = new JsonObject();
        JsonObject item = new JsonObject();
        item.addProperty("id", "minecraft:diamond");
        lot.add("item", item);
        lots.add(lot);
        box.add("box", lots);
        MarketService.applyNews(id, ok(box), true);
        assertTrue(MarketService.hasWaitingRow(id));
        MarketService.applyNews(id, ok(box), false);
        assertFalse(MarketService.hasWaitingRow(id), "a late answer after logout leaves nothing behind");
    }

    @Test
    void aQuoteFromAKnownOpenCountNeedsNoRelayCall() {
        JsonObject q = MarketService.quoteFor(160, 3);
        assertEquals(3, q.get("open").getAsInt());
        assertEquals(MarketFee.MAX_OPEN_LISTINGS, q.get("max").getAsInt());
        assertEquals(MarketFee.emeralds(160, 3), q.get("fee").getAsInt());
        assertEquals(MarketFee.percent(3), q.get("percent").getAsInt());
    }

    @Test
    void anUnprovenAccountSendsItsClientsSecretAndAProvenOneNever() {
        String u = "ab".repeat(16);
        MarketAccount.Account loose = new MarketAccount.Account(u, "Loose", null, "ranked");
        assertFalse(loose.body().has("secret"), "no secret yet: as before");
        MarketKeys.put(u, "not-a-secret");
        assertFalse(loose.body().has("secret"), "junk is ignored");
        MarketKeys.put(u, "c".repeat(64));
        assertEquals("c".repeat(64), loose.body().get("secret").getAsString());
        MarketAccount.Account proven = new MarketAccount.Account(u, "Loose", "s".repeat(40), "ranked");
        assertFalse(proven.body().has("secret"));
    }
}
