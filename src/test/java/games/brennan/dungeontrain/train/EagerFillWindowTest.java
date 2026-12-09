package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link EagerFillWindow}: the bootstrap eager fill's window and per-direction group counts. */
final class EagerFillWindowTest {

    private static final int TARGET = 35;
    private static final int GROUP = 3;

    @Test
    @DisplayName("fresh world (seed anchor 0): same window and 39-carriage total as before")
    void freshWorldUnchanged() {
        EagerFillWindow w = EagerFillWindow.of(0, TARGET, GROUP, 0, 0);
        assertEquals(-17, w.neededMin());
        assertEquals(17, w.neededMax());
        assertEquals(6, w.forwardGroups());
        assertEquals(6, w.backwardGroups());
        assertEquals(19, w.iterCap());
        assertEquals(39, (1 + w.forwardGroups() + w.backwardGroups()) * GROUP);
    }

    @Test
    @DisplayName("nap wake at carriage 2640: window centres there, not on carriage 0")
    void deepWakeCentresOnSeed() {
        EagerFillWindow w = EagerFillWindow.of(2640, TARGET, GROUP, 2640, 2640);
        assertEquals(2623, w.neededMin());
        assertEquals(2657, w.neededMax());
        assertEquals(6, w.forwardGroups());
        assertEquals(6, w.backwardGroups());
    }

    @Test
    @DisplayName("window centred on 0 with a seed at 2640 (the old bug): reach capped at the loop's cap, not ~886 groups")
    void wrongCentreStillCapped() {
        EagerFillWindow w = EagerFillWindow.of(0, TARGET, GROUP, 2640, 2640);
        assertEquals(0, w.forwardGroups());
        assertEquals(w.iterCap(), w.backwardGroups());
        assertTrue(w.backwardGroups() < 30);
    }

    @Test
    @DisplayName("seed already spans the window: nothing to spawn")
    void seedCoversWindow() {
        EagerFillWindow w = EagerFillWindow.of(0, 3, GROUP, -3, 3);
        assertEquals(0, w.forwardGroups());
        assertEquals(0, w.backwardGroups());
    }

    @Test
    @DisplayName("negative seed anchors (going backwards past 0) centre correctly")
    void negativeSeed() {
        EagerFillWindow w = EagerFillWindow.of(-300, TARGET, GROUP, -300, -300);
        assertEquals(-317, w.neededMin());
        assertEquals(-283, w.neededMax());
        assertEquals(6, w.forwardGroups());
        assertEquals(6, w.backwardGroups());
    }
}
