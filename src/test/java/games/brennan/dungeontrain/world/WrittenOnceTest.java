package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.world.WrittenOnce.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link WrittenOnce}: one write per save, and never a skip that the file was not seen to earn. */
final class WrittenOnceTest {

    private final WrittenOnce<Object> once = new WrittenOnce<>();
    private int writes;

    private boolean write(Object what, Result result) {
        return once.write(what, () -> {
            writes++;
            return result;
        });
    }

    @Test
    @DisplayName("the same save asked for three times is written once")
    void sameSaveOnce() {
        Object save = new Object();
        assertTrue(write(save, Result.SEEN));
        assertTrue(write(save, Result.SEEN));
        assertTrue(write(save, Result.SEEN));
        assertEquals(1, writes);
    }

    @Test
    @DisplayName("the next save is written, even when it is equal to the last")
    void nextSaveWritten() {
        String first = new String("player");
        String second = new String("player");
        assertTrue(write(first, Result.SEEN));
        assertTrue(write(second, Result.SEEN));
        assertEquals(2, writes);
        assertTrue(once.holds(second));
        assertFalse(once.holds(first));
    }

    @Test
    @DisplayName("a failed write answers false and is tried again")
    void failedWriteRetried() {
        Object save = new Object();
        assertFalse(write(save, Result.FAILED));
        assertTrue(write(save, Result.SEEN));
        assertEquals(2, writes);
    }

    @Test
    @DisplayName("a write the file did not show answers true but is written again when asked")
    void unseenWriteNotRemembered() {
        Object save = new Object();
        assertTrue(write(save, Result.UNSEEN));
        assertFalse(once.holds(save));
        assertTrue(write(save, Result.UNSEEN));
        assertEquals(2, writes);
    }

    @Test
    @DisplayName("a failed write of a new save forgets the old one: the file may hold neither")
    void failureForgetsTheLast() {
        Object first = new Object();
        Object second = new Object();
        assertTrue(write(first, Result.SEEN));
        assertFalse(write(second, Result.FAILED));
        assertTrue(write(first, Result.SEEN));
        assertEquals(3, writes);
    }

    @Test
    @DisplayName("no save to name (a server with no owner) is always written")
    void nullAlwaysWritten() {
        assertTrue(write(null, Result.SEEN));
        assertTrue(write(null, Result.SEEN));
        assertEquals(2, writes);
    }
}
