package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerCallCapTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    void onePlayerCannotFillTheQueue() {
        PlayerCallCap cap = new PlayerCallCap(MarketClient.PER_PLAYER);
        List<CompletableFuture<String>> pending = new ArrayList<>();
        int[] made = {0};
        for (int i = 0; i < MarketClient.PER_PLAYER; i++) {
            CompletableFuture<String> f = new CompletableFuture<>();
            pending.add(f);
            cap.run(A, () -> { made[0]++; return f; }, () -> "refused");
        }
        assertEquals(MarketClient.PER_PLAYER, cap.outstanding(A));
        CompletableFuture<String> over = cap.run(A, () -> { made[0]++; return new CompletableFuture<>(); }, () -> "refused");
        assertEquals("refused", over.join(), "answered at once, never queued");
        assertEquals(MarketClient.PER_PLAYER, made[0]);
        assertTrue(MarketClient.PER_PLAYER * 2 < MarketClient.MUTATION_QUEUE, "room left for everyone else");

        CompletableFuture<String> other = new CompletableFuture<>();
        cap.run(B, () -> other, () -> "refused");
        assertFalse(other.isDone(), "another player still gets through");

        pending.get(0).complete("ok");
        assertEquals(MarketClient.PER_PLAYER - 1, cap.outstanding(A), "an answer frees a place");
        cap.run(A, () -> new CompletableFuture<>(), () -> "refused");
        assertEquals(MarketClient.PER_PLAYER, cap.outstanding(A));
    }

    @Test
    void failedCallsAlsoFreeTheirPlace() {
        PlayerCallCap cap = new PlayerCallCap(2);
        CompletableFuture<String> f = new CompletableFuture<>();
        cap.run(A, () -> f, () -> "refused");
        f.completeExceptionally(new RuntimeException("boom"));
        assertEquals(0, cap.outstanding(A));
    }
}
