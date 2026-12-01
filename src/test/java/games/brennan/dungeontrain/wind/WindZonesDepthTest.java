package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wind fades below the train's base: full at and above it, half 8 down, a quarter 16 down, none from 32 down. */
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
    @DisplayName("8 below is half, 16 below a quarter, between the points it is a straight line")
    void partWay() {
        assertEquals(0.5, WindZones.depthFactor(TRAIN_Y - 8, TRAIN_Y), EPS);
        assertEquals(0.25, WindZones.depthFactor(TRAIN_Y - 16, TRAIN_Y), EPS);
        assertEquals(0.75, WindZones.depthFactor(TRAIN_Y - 4, TRAIN_Y), EPS);
        assertEquals(0.125, WindZones.depthFactor(TRAIN_Y - 24, TRAIN_Y), EPS);
    }

    @Test
    @DisplayName("from 32 blocks below there is no wind")
    void deep() {
        assertEquals(0.0, WindZones.depthFactor(TRAIN_Y - WindZones.DEPTH_FADE_BLOCKS, TRAIN_Y), EPS);
        assertEquals(0.0, WindZones.depthFactor(-64, TRAIN_Y), EPS);
    }

    @Test
    @DisplayName("the lower you go, the weaker it gets")
    void monotonic() {
        double last = Double.POSITIVE_INFINITY;
        for (int y = TRAIN_Y + 5; y >= TRAIN_Y - 40; y--) {
            double f = WindZones.depthFactor(y, TRAIN_Y);
            assertTrue(f <= last, "factor rose going down at y=" + y);
            last = f;
        }
    }
}
