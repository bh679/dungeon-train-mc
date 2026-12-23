package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An upload goes only after everyone here is saved. */
class SaveBeforeUploadTest {

    private final AtomicInteger saves = new AtomicInteger();

    private final SaveBeforeUpload.State state = new SaveBeforeUpload.State();

    @AfterEach
    void tidy() {
        state.cancelRetry();
    }

    private boolean save(boolean works) {
        saves.incrementAndGet();
        return works;
    }

    @Test
    void oneSaveCoversAWholeTick() {
        state.tick(true);
        assertTrue(state.once(false, () -> save(true)));
        assertTrue(state.once(false, () -> save(true)));
        assertEquals(1, saves.get());
    }

    @Test
    void theNextTickSavesAgain() {
        state.tick(true);
        state.once(false, () -> save(true));
        state.tick(true);
        state.once(false, () -> save(true));
        assertEquals(2, saves.get());
    }

    @Test
    void betweenTicksEveryUploadSaves() {
        state.tick(false);
        state.once(false, () -> save(true));
        state.once(false, () -> save(true));
        assertEquals(2, saves.get());
    }

    @Test
    void oneSaveCoversAStoppingServer() {
        state.tick(false);
        state.once(true, () -> save(true));
        state.once(true, () -> save(true));
        assertEquals(1, saves.get());
    }

    @Test
    void aFailedSaveHoldsTheUploadAndIsNotRepeatedThisTick() {
        state.tick(true);
        assertFalse(state.once(false, () -> save(false)));
        assertFalse(state.once(false, () -> save(true)));
        assertEquals(1, saves.get());
    }

    @Test
    void theNextServerStartsAfresh() {
        state.tick(true);
        assertFalse(state.once(false, () -> save(false)));
        SaveBeforeUpload.State next = new SaveBeforeUpload.State();
        next.tick(true);
        assertTrue(next.once(false, () -> save(true)));
    }

    @Test
    void aPausedGameFlushesAgain() throws InterruptedException {
        CountDownLatch flushed = new CountDownLatch(1);
        state.retryAfter(1, flushed::countDown);
        assertTrue(flushed.await(10, TimeUnit.SECONDS));
    }

    @Test
    void aStoppedServerIsNotFlushed() throws InterruptedException {
        AtomicInteger flushes = new AtomicInteger();
        state.retryAfter(100, flushes::incrementAndGet);
        state.cancelRetry();
        Thread.sleep(300);
        assertEquals(0, flushes.get());
    }

    @Test
    void onlyOneRetryWaits() throws InterruptedException {
        AtomicInteger flushes = new AtomicInteger();
        CountDownLatch last = new CountDownLatch(1);
        state.retryAfter(50, flushes::incrementAndGet);
        state.retryAfter(200, last::countDown);
        assertTrue(last.await(10, TimeUnit.SECONDS));
        assertEquals(0, flushes.get());
    }

    @Test
    void oneFailedPlayerFailsTheSave() {
        assertTrue(SaveBeforeUpload.all(List.<Boolean>of(), b -> b));
        assertTrue(SaveBeforeUpload.all(List.of(true, true), b -> b));
        AtomicInteger asked = new AtomicInteger();
        assertFalse(SaveBeforeUpload.all(List.of(false, true), b -> { asked.incrementAndGet(); return b; }));
        assertEquals(2, asked.get(), "the others are saved all the same");
    }

    @Test
    void onlyANewFileCountsAsWritten() {
        FileTime time = FileTime.fromMillis(1);
        FileState a = new FileState(time, "a", 5);
        assertTrue(SaveBeforeUpload.written(null, a));
        assertTrue(SaveBeforeUpload.written(a, new FileState(FileTime.fromMillis(2), "a", 5)));
        assertTrue(SaveBeforeUpload.written(a, new FileState(time, "b", 5)), "same second, another file");
        assertFalse(SaveBeforeUpload.written(a, new FileState(time, "a", 5)));
        assertFalse(SaveBeforeUpload.written(a, null));
    }
}
