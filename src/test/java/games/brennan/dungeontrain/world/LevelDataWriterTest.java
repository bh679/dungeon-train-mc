package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 10, unit = TimeUnit.SECONDS)
class LevelDataWriterTest {

    private static LevelDataWriter writer() {
        return new LevelDataWriter("test-level-data-io");
    }

    @Test
    void submitReturnsBeforeTheWriteFinishes() throws Exception {
        LevelDataWriter writer = writer();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        writer.submit(() -> {
            started.countDown();
            await(release);
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(writer.isBusy(), "submit returned while the write was still running");
        release.countDown();
        assertTrue(writer.drain());
        assertFalse(writer.isBusy());
    }

    @Test
    void writesRunOffTheCallingThread() {
        LevelDataWriter writer = writer();
        AtomicReference<Thread> ran = new AtomicReference<>();
        writer.submit(() -> ran.set(Thread.currentThread()));
        writer.drain();
        assertNotEquals(Thread.currentThread(), ran.get());
        assertFalse(ran.get().isDaemon(), "a daemon writer could be cut off mid-write at JVM exit");
    }

    @Test
    void writesRunOneAtATimeInSubmitOrder() {
        LevelDataWriter writer = writer();
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < 5; i++) {
            int n = i;
            writer.submit(() -> order.add(n));
            writer.drain();
        }
        assertEquals(List.of(0, 1, 2, 3, 4), order);
    }

    @Test
    void aWaitingWriteIsReplacedByANewerOne() throws Exception {
        LevelDataWriter writer = writer();
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        writer.submit(() -> {
            started.countDown();
            await(release);
            order.add("first");
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        writer.submit(() -> order.add("middle"));
        writer.submit(() -> order.add("last"));
        release.countDown();
        writer.drain();
        assertEquals(List.of("first", "last"), order, "the stale middle write must never reach disk");
    }

    @Test
    void drainWaitsForTheWriteInProgressAndTheQueuedOne() throws Exception {
        LevelDataWriter writer = writer();
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        writer.submit(() -> {
            started.countDown();
            await(release);
            order.add("running");
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        writer.submit(() -> order.add("queued"));
        Thread releaser = new Thread(() -> {
            sleep(100);
            release.countDown();
        });
        releaser.start();
        assertTrue(writer.drain());
        order.add("after drain");
        assertEquals(List.of("running", "queued", "after drain"), order);
        releaser.join();
    }

    @Test
    void drainOnAnIdleWriterReturnsAtOnce() {
        assertTrue(writer().drain());
    }

    @Test
    void aFailedWriteDoesNotStopTheWriter() {
        LevelDataWriter writer = writer();
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        writer.submit(() -> {
            throw new IllegalStateException("disk full");
        });
        writer.drain();
        writer.submit(() -> order.add("next"));
        writer.drain();
        assertEquals(List.of("next"), order);
        assertFalse(writer.isBusy());
    }

    @Test
    void anInterruptedDrainReportsItAndKeepsTheFlag() throws Exception {
        LevelDataWriter writer = writer();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        writer.submit(() -> {
            started.countDown();
            await(release);
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        Thread.currentThread().interrupt();
        assertFalse(writer.drain());
        assertTrue(Thread.interrupted(), "interrupt flag was swallowed");
        release.countDown();
        assertTrue(writer.drain());
    }

    @Test
    void nullWriteIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> writer().submit(null));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
