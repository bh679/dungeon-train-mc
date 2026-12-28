package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for {@link SableWrites}: the bytes that reach the file, and when a write is queued. */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
final class SableWritesTest {

    @Test
    void aWriteIsQueuedOnlyOnASaveThatIsNotAFlushSaveAndOnlyWhereAvailable() {
        assertTrue(SableWrites.shouldQueue(true, false));
        assertFalse(SableWrites.shouldQueue(true, true));
        assertFalse(SableWrites.shouldQueue(false, false));
        assertFalse(SableWrites.shouldQueue(false, true));
    }

    @Test
    void aQueuedWriteTakesTheWholeBufferAtOnceAndReachesTheFileLater(@TempDir Path dir) throws Exception {
        SableFileCloser closer = new SableFileCloser("test-sable-write-io", 4);
        CountDownLatch disk = new CountDownLatch(1);
        Path path = dir.resolve("r.0.0.slvr");
        try (FileChannel channel = open(path)) {
            assertTrue(closer.submitWrite("slow", 0, () -> await(disk)));
            ByteBuffer source = ByteBuffer.wrap(new byte[] {9, 1, 2, 3, 4, 9});
            source.position(1).limit(5);

            assertEquals(4, SableWrites.queue(closer, "data", channel, source, 2L));

            assertFalse(source.hasRemaining(), "a full write leaves nothing in the buffer");
            assertEquals(0L, channel.size(), "the write waited for nothing, so nothing is in the file yet");
            source.clear().put(new byte[6]); // Sable reuses its buffers; the queued bytes must be a copy
            disk.countDown();
            assertTrue(closer.drain());
            assertArrayEquals(new byte[] {0, 0, 1, 2, 3, 4}, Files.readAllBytes(path));
        }
    }

    @Test
    void writesToOnePlaceLandInTheOrderTheyWereMade(@TempDir Path dir) throws Exception {
        SableFileCloser closer = new SableFileCloser("test-sable-write-io", 4);
        Path path = dir.resolve("r.0.0.slvr");
        try (FileChannel channel = open(path)) {
            for (byte i = 1; i <= 50; i++) {
                SableWrites.queue(closer, "header", channel, ByteBuffer.wrap(new byte[] {i, i}), 0L);
            }
            assertTrue(closer.drain());
            assertArrayEquals(new byte[] {50, 50}, Files.readAllBytes(path));
        }
    }

    @Test
    void aFullQueueIsWaitedForAndTheWriteMadeInPlaceBehindIt(@TempDir Path dir) throws Exception {
        SableFileCloser closer = new SableFileCloser("test-sable-write-io", 4, 3L);
        CountDownLatch disk = new CountDownLatch(1);
        Path path = dir.resolve("r.0.0.slvr");
        try (FileChannel channel = open(path)) {
            // Holds the worker, so the first write is still queued when the second one is made.
            assertTrue(closer.submitWrite("slow", 0, () -> await(disk)));
            assertEquals(3, SableWrites.queue(closer, "first", channel, ByteBuffer.wrap(new byte[] {1, 1, 1}), 0L));
            FutureTask<Integer> second = new FutureTask<>(
                () -> SableWrites.queue(closer, "second", channel, ByteBuffer.wrap(new byte[] {2, 2}), 0L));
            Thread caller = new Thread(second, "test-sable-write-caller");
            caller.start();

            assertTrue(reachesAWait(caller), "the refused write waits for the queue");
            assertEquals(0L, channel.size(), "nothing is written while the queue is held");
            disk.countDown();

            assertEquals(2, second.get(5, TimeUnit.SECONDS));
            assertFalse(closer.isBusy(), "the refused write waited for the queue");
            assertArrayEquals(new byte[] {2, 2, 1}, Files.readAllBytes(path));
        } finally {
            disk.countDown();
        }
    }

    /** Returns once {@code thread} is blocked in a wait (true) or has ended without one (false). */
    private static boolean reachesAWait(Thread thread) {
        while (thread.isAlive() && !Thread.currentThread().isInterrupted()) {
            if (thread.getState() == Thread.State.WAITING) return true;
            Thread.onSpinWait();
        }
        return false;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static FileChannel open(Path path) throws IOException {
        return FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
    }
}
