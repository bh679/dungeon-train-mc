package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.portal.tribute.TributeRoomStore.Landed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomStoreAwaitTest {

    private static final Duration LONG = Duration.ofSeconds(10);
    private static final Duration SHORT = Duration.ofMillis(100);

    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @AfterEach
    void stop() {
        io.shutdownNow();
    }

    private static boolean hang(CountDownLatch until) {
        try {
            return until.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Test
    void anAnswerInTimeIsTheWritesOwn() {
        assertEquals(Landed.YES, TributeRoomStore.await(io, () -> true, LONG));
        assertEquals(Landed.NO, TributeRoomStore.await(io, () -> false, LONG));
        assertEquals(Landed.NO, TributeRoomStore.await(io, () -> { throw new IllegalStateException("disk"); }, LONG));
    }

    @Test
    @DisplayName("a write that had not started when the wait ended is a no, and never runs: what it held goes back")
    void notStarted() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        io.submit(() -> hang(busy));
        AtomicBoolean ran = new AtomicBoolean();
        assertEquals(Landed.NO, TributeRoomStore.await(io, () -> { ran.set(true); return true; }, SHORT));
        busy.countDown();
        io.submit(() -> {}).get(10, TimeUnit.SECONDS);
        assertFalse(ran.get());
    }

    @Test
    @DisplayName("a write still running when the wait ended may land yet")
    void stillRunning() {
        CountDownLatch slow = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        try {
            Landed landed = TributeRoomStore.await(io, () -> { started.countDown(); return hang(slow); }, Duration.ofMillis(500));
            assertEquals(0, started.getCount(), "the write should have started");
            assertEquals(Landed.UNKNOWN, landed);
        } finally {
            slow.countDown();
        }
    }
}
