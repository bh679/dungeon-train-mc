package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wind fades smoothly below the train's base: 100% at it, 50% 8 down, ~30% 16 down, ~16% 32 down, ~8% 64 down, toward 0. */
final class WindZonesDepthTest {

    private static final int TRAIN_Y = 78;
    private static final double EPS = 1e-9;

    @Test
    @DisplayName("at or above the train's base the wind is full")
    void aboveBase() {
        assertEquals(1.0, WindZones.depthFactor(TRAIN_Y, TRAIN_Y), EPS);
        assertEquals(1.0, WindZones.depthFactor(TRAIN_Y + 40, TRAIN_Y), EPS);
    }

    @Test
    @DisplayName("half at 8 below, then about 30%, 16% and 8% at 16, 32 and 64 below")
    void points() {
        assertEquals(0.5, WindZones.depthFactor(TRAIN_Y - 8, TRAIN_Y), EPS);
        assertEquals(0.30, WindZones.depthFactor(TRAIN_Y - 16, TRAIN_Y), 0.005);
        assertEquals(0.16, WindZones.depthFactor(TRAIN_Y - 32, TRAIN_Y), 0.005);
        assertEquals(0.076, WindZones.depthFactor(TRAIN_Y - 64, TRAIN_Y), 0.005);
    }

    @Test
    @DisplayName("deep down it keeps closing in on 0 without reaching it")
    void deep() {
        double at128 = WindZones.depthFactor(TRAIN_Y - 128, TRAIN_Y);
        assertTrue(at128 > 0.0 && at128 < 0.05, "128 below: " + at128);
        assertTrue(WindZones.depthFactor(-64, TRAIN_Y) < at128);
    }

    @Test
    @DisplayName("the lower you go, the weaker it gets")
    void monotonic() {
        double last = Double.POSITIVE_INFINITY;
        for (int y = TRAIN_Y + 5; y >= TRAIN_Y - 200; y--) {
            double f = WindZones.depthFactor(y, TRAIN_Y);
            assertTrue(f <= last && (y >= TRAIN_Y || f < last), "factor did not fall going down at y=" + y);
            last = f;
        }
    }
}
