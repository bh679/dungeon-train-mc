package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An upload goes only after everyone here is saved. */
class SaveBeforeUploadTest {

    private final AtomicInteger saves = new AtomicInteger();

    @AfterEach
    void tidy() {
        SaveBeforeUpload.reset(false);
    }

    private boolean save(boolean works) {
        saves.incrementAndGet();
        return works;
    }

    @Test
    void oneSaveCoversAWholeTick() {
        SaveBeforeUpload.reset(true);
        assertTrue(SaveBeforeUpload.once(false, () -> save(true)));
        assertTrue(SaveBeforeUpload.once(false, () -> save(true)));
        assertEquals(1, saves.get());
    }

    @Test
    void theNextTickSavesAgain() {
        SaveBeforeUpload.reset(true);
        SaveBeforeUpload.once(false, () -> save(true));
        SaveBeforeUpload.reset(true);
        SaveBeforeUpload.once(false, () -> save(true));
        assertEquals(2, saves.get());
    }

    @Test
    void betweenTicksEveryUploadSaves() {
        SaveBeforeUpload.reset(false);
        SaveBeforeUpload.once(false, () -> save(true));
        SaveBeforeUpload.once(false, () -> save(true));
        assertEquals(2, saves.get());
    }

    @Test
    void oneSaveCoversAStoppingServer() {
        SaveBeforeUpload.reset(false);
        SaveBeforeUpload.once(true, () -> save(true));
        SaveBeforeUpload.once(true, () -> save(true));
        assertEquals(1, saves.get());
    }

    @Test
    void aFailedSaveHoldsTheUploadAndIsNotRepeatedThisTick() {
        SaveBeforeUpload.reset(true);
        assertFalse(SaveBeforeUpload.once(false, () -> save(false)));
        assertFalse(SaveBeforeUpload.once(false, () -> save(true)));
        assertEquals(1, saves.get());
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
