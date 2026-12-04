package games.brennan.dungeontrain.client.snapshot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link OffloadOrder}: which ride photo the gallery offloads next. Arrays are oldest → newest. */
final class OffloadOrderTest {

    private static final int MAX = OffloadOrder.MAX_FAILURES;

    @Test
    @DisplayName("with no failures, the oldest candidate goes first")
    void oldestFirst() {
        assertEquals(0, OffloadOrder.pick(new boolean[]{true, true, true}, new int[]{0, 0, 0}, MAX));
        assertEquals(1, OffloadOrder.pick(new boolean[]{false, true, true}, new int[]{0, 0, 0}, MAX));
    }

    @Test
    @DisplayName("a photo whose write failed yields to newer ones that have not failed")
    void failedYields() {
        assertEquals(1, OffloadOrder.pick(new boolean[]{true, true, true}, new int[]{1, 0, 0}, MAX));
    }

    @Test
    @DisplayName("among equal failure counts the oldest goes first")
    void tiesKeepOldest() {
        assertEquals(0, OffloadOrder.pick(new boolean[]{true, true}, new int[]{2, 2}, MAX));
        assertEquals(1, OffloadOrder.pick(new boolean[]{true, true, true}, new int[]{2, 1, 1}, MAX));
    }

    @Test
    @DisplayName("a photo at the failure limit is never tried again")
    void givenUpAtLimit() {
        assertEquals(1, OffloadOrder.pick(new boolean[]{true, true}, new int[]{MAX, MAX - 1}, MAX));
        assertEquals(-1, OffloadOrder.pick(new boolean[]{true, true}, new int[]{MAX, MAX + 2}, MAX));
    }

    @Test
    @DisplayName("nothing eligible (or nothing at all) gives -1")
    void noneEligible() {
        assertEquals(-1, OffloadOrder.pick(new boolean[]{false, false}, new int[]{0, 0}, MAX));
        assertEquals(-1, OffloadOrder.pick(new boolean[0], new int[0], MAX));
    }
}
