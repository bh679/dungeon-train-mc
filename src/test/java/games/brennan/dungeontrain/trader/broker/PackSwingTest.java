package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PackSwing}: the approved back-to-front swing of the Edible Backpack. */
final class PackSwingTest {

    @Test
    @DisplayName("swing 0 is mockup A (on the back), swing 1 is mockup E (front, below the arms)")
    void endPoses() {
        PackSwing.Pose back = PackSwing.pose(0f);
        assertEquals(0f, back.x(), 1e-4);
        assertEquals(6.5f, back.y(), 1e-4);
        assertEquals(4.5f, back.z(), 1e-4);
        assertEquals(0f, back.yaw(), 1e-4);
        assertEquals(1f, back.scale(), 1e-4);
        PackSwing.Pose front = PackSwing.pose(1f);
        assertEquals(0f, front.x(), 1e-3);
        assertEquals(13f, front.y(), 1e-4);
        assertEquals(-4.5f, front.z(), 1e-3);
        assertEquals((float) Math.PI, front.yaw(), 1e-4);
        assertEquals(0.8f, front.scale(), 1e-4);
    }

    @Test
    @DisplayName("it passes round the trader's right side, clear of the body")
    void roundTheSide() {
        PackSwing.Pose mid = PackSwing.pose(0.5f);
        assertTrue(mid.x() < -5.5f, "x " + mid.x());
        assertEquals(0f, mid.z(), 1e-3);
    }

    @Test
    @DisplayName("easing is monotonic with no jump at either end")
    void easing() {
        float prev = -1f;
        for (int i = 0; i <= 100; i++) {
            float e = PackSwing.ease(i / 100f);
            assertTrue(e >= prev, "not monotonic at " + i);
            prev = e;
        }
        assertEquals(0f, PackSwing.ease(-3f), 1e-6);
        assertEquals(1f, PackSwing.ease(7f), 1e-6);
        assertTrue(PackSwing.ease(0.01f) < 0.001f);
    }

    @Test
    @DisplayName("ten ticks take it all the way, and it stops at each end")
    void stepping() {
        float s = 0f;
        for (int i = 0; i < 10; i++) s = PackSwing.step(s, true);
        assertEquals(1f, s, 1e-5);
        assertEquals(1f, PackSwing.step(s, true), 1e-6);
        for (int i = 0; i < 10; i++) s = PackSwing.step(s, false);
        assertEquals(0f, s, 1e-5);
        assertEquals(0f, PackSwing.step(s, false), 1e-6);
    }
}
