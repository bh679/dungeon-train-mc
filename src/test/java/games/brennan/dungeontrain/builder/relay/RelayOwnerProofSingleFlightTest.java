package games.brennan.dungeontrain.builder.relay;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Callers asking at the same moment share one proof attempt. */
class RelayOwnerProofSingleFlightTest {

    @Test
    void concurrentCallersStartOneAttempt() throws Exception {
        String key = "https://relay.test|" + UUID.randomUUID();
        AtomicInteger starts = new AtomicInteger();
        CompletableFuture<SharedCarriageClient.OwnerProof> inFlight = new CompletableFuture<>();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<CompletableFuture<SharedCarriageClient.OwnerProof>>> calls = new ArrayList<>();
            for (int i = 0; i < 32; i++) {
                calls.add(pool.submit(() -> {
                    go.await();
                    return RelayOwnerProof.shared(key, () -> {
                        starts.incrementAndGet();
                        return inFlight;
                    });
                }));
            }
            go.countDown();
            List<CompletableFuture<SharedCarriageClient.OwnerProof>> got = new ArrayList<>();
            for (var c : calls) got.add(c.get(5, TimeUnit.SECONDS));
            SharedCarriageClient.OwnerProof proof = new SharedCarriageClient.OwnerProof("Ash", "00000000aa");
            inFlight.complete(proof);
            assertEquals(1, starts.get());
            for (var f : got) assertSame(proof, f.get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anAttemptThatEndsAtOnceFreesItsSlot() throws Exception {
        String key = "https://relay.test|" + UUID.randomUUID();
        AtomicInteger starts = new AtomicInteger();
        for (int i = 0; i < 3; i++) {
            assertNull(RelayOwnerProof.shared(key, () -> {
                starts.incrementAndGet();
                return CompletableFuture.completedFuture(null);
            }).get(5, TimeUnit.SECONDS));
        }
        assertEquals(3, starts.get());
    }

    @Test
    void aFailedAttemptIsNoProofNotAnError() throws Exception {
        String key = "https://relay.test|" + UUID.randomUUID();
        assertNull(RelayOwnerProof.shared(key, () -> CompletableFuture.failedFuture(new RuntimeException("x")))
            .get(5, TimeUnit.SECONDS));
        assertNull(RelayOwnerProof.shared(key, () -> { throw new IllegalStateException("y"); })
            .get(5, TimeUnit.SECONDS));
        assertNull(RelayOwnerProof.shared(key, () -> { throw new NoClassDefFoundError("z"); })
            .get(5, TimeUnit.SECONDS));
        assertNull(RelayOwnerProof.shared(key, () -> null).get(5, TimeUnit.SECONDS));
    }
}
