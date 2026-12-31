package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link MobPearlGoal}: when a throw is worth it, and where it comes down. */
final class MobPearlGoalTest {

    @Test
    @DisplayName("only from 8 to 32 blocks away")
    void range() {
        assertFalse(MobPearlGoal.worthAThrow(7.9));
        assertTrue(MobPearlGoal.worthAThrow(8));
        assertTrue(MobPearlGoal.worthAThrow(32));
        assertFalse(MobPearlGoal.worthAThrow(32.1));
    }

    @Test
    @DisplayName("the throw reaches the height it was aimed at, over the whole range, up and down")
    void aim() {
        for (double flat = 6.5; flat <= 30.5; flat += 1.0) {
            for (double rise = -6; rise <= 4; rise += 1.0) {
                double pitch = MobPearlGoal.pitchFor(flat, rise);
                assertEquals(rise, MobPearlGoal.riseAfter(flat, pitch), 0.35, "flat " + flat + " rise " + rise);
            }
        }
    }

    @Test
    @DisplayName("a throw along a carriage stays low enough to clear its roof")
    void staysLow() {
        double pitch = MobPearlGoal.pitchFor(12, -1.6);
        double top = 0;
        for (double x = 0; x <= 12; x += 0.5) top = Math.max(top, MobPearlGoal.riseAfter(x, pitch));
        assertTrue(top < 1.0, "rose " + top);
    }
}
