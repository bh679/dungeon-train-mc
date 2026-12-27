package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.FarTeleportSnap.Space;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static games.brennan.dungeontrain.client.FarTeleportSnap.MAX_SMOOTHED_DISTANCE_SQR;
import static games.brennan.dungeontrain.client.FarTeleportSnap.shouldSnap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Pure-logic coverage for {@link FarTeleportSnap#shouldSnap}. */
final class FarTeleportSnapTest {

    private static final double FAR = 720.0 * 720.0;

    @ParameterizedTest(name = "mob in {0}, far target in {1}: placed at once = {2}")
    @CsvSource({
        "WORLD, WORLD, true",
        "WORLD, CARRIAGE, true",
        "WORLD, MISSING_CARRIAGE, false",
        "CARRIAGE, WORLD, false",
        "CARRIAGE, CARRIAGE, false",
        "CARRIAGE, MISSING_CARRIAGE, false",
        "MISSING_CARRIAGE, WORLD, false",
        "MISSING_CARRIAGE, CARRIAGE, false",
        "MISSING_CARRIAGE, MISSING_CARRIAGE, false",
    })
    void farJumps(Space self, Space target, boolean expected) {
        assertEquals(expected, shouldSnap(self, target, FAR));
    }

    @ParameterizedTest
    @EnumSource(Space.class)
    @DisplayName("a short jump still slides")
    void nearJumpsSlide(Space target) {
        assertFalse(shouldSnap(Space.WORLD, target, 10.0 * 10.0));
    }

    @Test
    @DisplayName("exactly 64 blocks still slides, a hair over does not")
    void boundary() {
        assertEquals(64.0 * 64.0, MAX_SMOOTHED_DISTANCE_SQR);
        assertFalse(shouldSnap(Space.WORLD, Space.WORLD, MAX_SMOOTHED_DISTANCE_SQR));
        assertEquals(true, shouldSnap(Space.WORLD, Space.WORLD, Math.nextUp(MAX_SMOOTHED_DISTANCE_SQR)));
    }
}
