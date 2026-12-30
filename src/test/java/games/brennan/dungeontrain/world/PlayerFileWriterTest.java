package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 10, unit = TimeUnit.SECONDS)
class PlayerFileWriterTest {

    private static final Path A = Path.of("stats", "a.json");
    private static final Path B = Path.of("stats", "b.json");

    private final PlayerFileWriter writer = new PlayerFileWriter("test-player-files");
    private final List<String> done = Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void leaveNoAutosave() {
        AutosaveStats.setInAutosave(false);
    }

    /** Occupies the worker until the returned latch is released. */
    private CountDownLatch block(Path file) throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        writer.submit(file, () -> {
            started.countDown();
            waitFor(release);
            done.add("blocked");
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        return release;
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void writesOffTheCallingThreadOnOneThatOutlivesTheGame() {
        AtomicReference<Thread> ran = new AtomicReference<>();
        writer.submit(A, () -> ran.set(Thread.currentThread()));
        assertTrue(writer.drainAll());
        assertNotEquals(Thread.currentThread(), ran.get());
        assertFalse(ran.get().isDaemon(), "a daemon writer could be cut off mid-write at JVM exit");
    }

    @Test
    void filesAreWrittenInTheOrderTheyCame() throws Exception {
        CountDownLatch release = block(A);
        writer.submit(B, () -> done.add("b"));
        writer.submit(A, () -> done.add("a"));
        release.countDown();
        writer.drainAll();
        assertEquals(List.of("blocked", "b", "a"), done);
    }

    @Test
    void aNewerCopyReplacesOneStillWaitingForTheSameFileOnly() throws Exception {
        CountDownLatch release = block(B);
        writer.submit(A, () -> done.add("a old"));
        writer.submit(B, () -> done.add("b"));
        writer.submit(Path.of("stats", ".", "a.json"), () -> done.add("a new"));
        release.countDown();
        writer.drainAll();
        assertEquals(List.of("blocked", "a new", "b"), done);
    }

    @Test
    void drainWaitsForTheWriteInProgress() throws Exception {
        CountDownLatch release = block(A);
        AtomicBoolean drained = new AtomicBoolean();
        Thread waiter = new Thread(() -> {
            writer.drain(A);
            drained.set(true);
        });
        waiter.start();
        waiter.join(100);
        assertFalse(drained.get(), "the file is still being written");
        release.countDown();
        waiter.join(5_000);
        assertTrue(drained.get());
        assertEquals(List.of("blocked"), done);
    }

    @Test
    void drainOfAnIdleFileDoesNotWaitForOthers() throws Exception {
        CountDownLatch release = block(A);
        assertTrue(writer.drain(B));
        release.countDown();
        writer.drainAll();
    }

    @Test
    void anInterruptedDrainSaysSo() throws Exception {
        CountDownLatch release = block(A);
        Thread.currentThread().interrupt();
        assertFalse(writer.drain(A));
        assertTrue(Thread.interrupted(), "the interrupt is kept for the caller");
        release.countDown();
        writer.drainAll();
    }

    @Test
    void aFailedWriteDoesNotStopTheNext() {
        writer.submit(A, () -> {
            throw new IOException("disk full");
        });
        writer.submit(B, () -> done.add("b"));
        assertTrue(writer.drainAll());
        assertEquals(List.of("b"), done);
        writer.submit(A, () -> done.add("a"));
        writer.drainAll();
        assertEquals(List.of("b", "a"), done);
    }

    @Test
    void onlyAnOwnersFileInTheAutosaveIsDeferred() {
        assertFalse(PlayerFileWriter.defersPlayerFile(true), "any other save is on disk when it returns");
        AutosaveStats.setInAutosave(true);
        assertTrue(PlayerFileWriter.defersPlayerFile(true));
        assertFalse(PlayerFileWriter.defersPlayerFile(false), "a guest is read back from this very file");
    }

    @Test
    void aMarketSaveDefersRecordsButNeverThePlayerFile() {
        assertFalse(PlayerFileWriter.defersRecords());
        PlayerFileWriter.deferringRecords(() -> {
            assertTrue(PlayerFileWriter.defersRecords());
            assertFalse(PlayerFileWriter.defersPlayerFile(true));
        });
        assertFalse(PlayerFileWriter.defersRecords());
        assertThrows(IllegalStateException.class, () -> PlayerFileWriter.deferringRecords(() -> {
            throw new IllegalStateException();
        }));
        assertFalse(PlayerFileWriter.defersRecords(), "a failed save leaves nothing deferred");
    }
}
