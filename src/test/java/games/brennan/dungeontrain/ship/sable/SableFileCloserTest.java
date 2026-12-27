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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for {@link SableFileCloser}. The slow disk is a sync that waits on a latch, or sleeps. */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
final class SableFileCloserTest {

    private static SableFileCloser closer(int capacity) {
        return new SableFileCloser("test-sable-close-io", capacity);
    }

    @Test
    void anAutosavesWorthOfClosesReturnsBeforeTheDiskAnswers() {
        SableFileCloser closer = closer(128);
        CountDownLatch disk = new CountDownLatch(1);
        List<String> done = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < 20; i++) {
            int file = i;
            assertTrue(closer.submit("f" + i, () -> await(disk), () -> done.add("close" + file)));
        }

        assertTrue(done.isEmpty(), "submit waited for the disk");
        assertTrue(closer.isBusy());
        disk.countDown();
        assertTrue(closer.drain());
        assertEquals(20, done.size());
    }

    @Test
    void drainReturnsOnlyAfterEveryFileIsSyncedAndClosedInOrder() {
        SableFileCloser closer = closer(128);
        List<String> done = Collections.synchronizedList(new ArrayList<>());
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            int file = i;
            closer.submit("f" + i, () -> {
                slowDisk();
                done.add("sync" + file);
            }, () -> done.add("close" + file));
            expected.add("sync" + i);
            expected.add("close" + i);
        }

        assertTrue(closer.drain());

        assertEquals(expected, done);
        assertFalse(closer.isBusy());
    }

    @Test
    void drainWithNothingQueuedReturnsAtOnceAndTheCloserWorksAgainAfterwards() {
        SableFileCloser closer = closer(4);
        AtomicBoolean closed = new AtomicBoolean();
        assertTrue(closer.drain());
        closer.submit("a", () -> { }, () -> { });
        assertTrue(closer.drain());
        closer.submit("b", () -> { }, () -> closed.set(true));
        assertTrue(closer.drain());
        assertTrue(closed.get());
    }

    @Test
    void aFullQueueRefusesSoTheCallerClosesTheFileItself() throws Exception {
        SableFileCloser closer = closer(2);
        CountDownLatch disk = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean refusedRan = new AtomicBoolean();
        closer.submit("in progress", () -> {
            started.countDown();
            await(disk);
        }, () -> { });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(closer.submit("waiting 1", () -> { }, () -> { }));
        assertTrue(closer.submit("waiting 2", () -> { }, () -> { }));

        assertFalse(closer.submit("one too many", () -> refusedRan.set(true), () -> refusedRan.set(true)));

        disk.countDown();
        closer.drain();
        assertFalse(refusedRan.get(), "a refused close must not run here as well");
    }

    @Test
    void aFailedSyncStillClosesTheFileAndTheNextOneRuns() {
        SableFileCloser closer = closer(4);
        List<String> done = Collections.synchronizedList(new ArrayList<>());
        closer.submit("bad disk", () -> {
            throw new IOException("sync failed");
        }, () -> done.add("closed bad"));
        closer.submit("bad close", () -> { }, () -> {
            throw new IOException("close failed");
        });
        closer.submit("good", () -> done.add("synced good"), () -> done.add("closed good"));

        assertTrue(closer.drain());

        assertEquals(List.of("closed bad", "synced good", "closed good"), done);
    }

    @Test
    void closesRunOnANonDaemonThreadOfTheirOwn() {
        SableFileCloser closer = closer(4);
        AtomicReference<Thread> ran = new AtomicReference<>();
        closer.submit("a", () -> ran.set(Thread.currentThread()), () -> { });
        closer.drain();
        assertNotEquals(Thread.currentThread(), ran.get());
        assertFalse(ran.get().isDaemon(), "a daemon worker could be cut off at JVM exit");
    }

    @Test
    void anInterruptedDrainSaysSoAndKeepsTheInterrupt() {
        SableFileCloser closer = closer(4);
        CountDownLatch disk = new CountDownLatch(1);
        closer.submit("a", () -> await(disk), () -> { });
        Thread.currentThread().interrupt();
        assertFalse(closer.drain());
        assertTrue(Thread.interrupted());
        disk.countDown();
        assertTrue(closer.drain());
    }

    @Test
    void missingStepsAreRejected() {
        SableFileCloser closer = closer(4);
        assertThrows(IllegalArgumentException.class, () -> closer.submit("a", null, () -> { }));
        assertThrows(IllegalArgumentException.class, () -> closer.submit("a", () -> { }, null));
    }

    @Test
    void aFileReopenedAndWrittenWhileItsOldCloseWaitsKeepsTheNewData(@TempDir Path dir) throws Exception {
        SableFileCloser closer = closer(4);
        CountDownLatch disk = new CountDownLatch(1);
        Path path = dir.resolve("r.0.0.0.slvls");
        byte[] header = new byte[4096];
        byte[] train = "a train moved back in".getBytes();

        FileChannel old = open(path);
        old.write(ByteBuffer.wrap(header), 0); // emptied and padded on the server thread
        closer.submit(path.toString(), () -> {
            await(disk);
            old.force(true);
        }, old::close);

        try (FileChannel reopened = open(path)) {
            assertEquals(4096, reopened.size(), "the reopened file already sees the padded length");
            reopened.write(ByteBuffer.wrap(train), 4096);
            disk.countDown();
            assertTrue(closer.drain());
            assertFalse(old.isOpen());
            reopened.force(true);
        }

        byte[] all = Files.readAllBytes(path);
        assertEquals(4096 + train.length, all.length);
        assertArrayEquals(train, java.util.Arrays.copyOfRange(all, 4096, all.length));
    }

    private static FileChannel open(Path path) throws IOException {
        return FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
    }

    @Test
    void writesAndClosesRunInTheOrderTheyWereQueued() {
        SableFileCloser closer = closer(128);
        CountDownLatch disk = new CountDownLatch(1);
        List<String> done = Collections.synchronizedList(new ArrayList<>());

        assertTrue(closer.submitWrite("a", 10, () -> { await(disk); done.add("write a"); }));
        assertTrue(closer.submit("a", () -> done.add("sync a"), () -> done.add("close a")));
        assertTrue(closer.submitWrite("b", 10, () -> done.add("write b")));

        assertTrue(done.isEmpty(), "submitWrite waited for the disk");
        disk.countDown();
        assertTrue(closer.drain());
        assertEquals(List.of("write a", "sync a", "close a", "write b"), done);
    }

    @Test
    void writesPastTheByteCapAreRefusedUntilTheQueueEmpties() {
        SableFileCloser closer = new SableFileCloser("test-sable-close-io", 1, 100L);
        CountDownLatch disk = new CountDownLatch(1);

        assertTrue(closer.submitWrite("a", 60, () -> await(disk)));
        assertTrue(closer.submitWrite("b", 40, () -> { }));
        assertFalse(closer.submitWrite("c", 1, () -> { }), "101 bytes would be waiting");
        assertTrue(closer.submit("d", () -> { }, () -> { }), "waiting writes don't use up the closes");

        disk.countDown();
        assertTrue(closer.drain());
        assertTrue(closer.submitWrite("c", 100, () -> { }));
        assertTrue(closer.drain());
    }

    @Test
    void aFailedWriteIsSkippedAndTheNextOneRuns() {
        SableFileCloser closer = closer(128);
        AtomicBoolean second = new AtomicBoolean();

        assertTrue(closer.submitWrite("bad", 1, () -> { throw new IOException("disk full"); }));
        assertTrue(closer.submitWrite("good", 1, () -> second.set(true)));

        assertTrue(closer.drain());
        assertTrue(second.get());
    }

    @Test
    void drainOnTheQueuesOwnThreadReturnsAtOnce() {
        SableFileCloser closer = closer(128);
        AtomicBoolean drained = new AtomicBoolean();

        assertTrue(closer.submitWrite("pad", 0, () -> drained.set(closer.drain())));
        assertTrue(closer.submitWrite("after", 0, () -> { }));

        assertTrue(closer.drain());
        assertTrue(drained.get(), "a step that drains would otherwise wait for itself forever");
    }

    @Test
    void waitingForOneFileDoesNotWaitForTheOthersQueuedBehindIt() {
        SableFileCloser closer = closer(128);
        CountDownLatch diskA = new CountDownLatch(1);
        CountDownLatch diskB = new CountDownLatch(1);
        List<String> done = Collections.synchronizedList(new ArrayList<>());

        assertTrue(closer.drain("a"), "nothing queued for it");
        assertTrue(closer.submitWrite("a", 1, () -> { await(diskA); done.add("write a"); }));
        assertTrue(closer.submit("a", () -> done.add("sync a"), () -> done.add("close a")));
        assertTrue(closer.submitWrite("b", 1, () -> { await(diskB); done.add("write b"); }));

        assertTrue(closer.drain("never queued"));
        diskA.countDown();
        assertTrue(closer.drain("a"));

        assertEquals(List.of("write a", "sync a", "close a"), done, "a is done, b still waits");
        assertTrue(closer.isBusy());
        diskB.countDown();
        assertTrue(closer.drain("b"));
        assertTrue(closer.drain());
        assertEquals(4, done.size());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void slowDisk() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
