package games.brennan.dungeontrain.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BruteChargeTest {

    @Test
    void chargesOnlyWhileReadyWithTicksLeft() {
        assertTrue(BruteCharge.isCharging(true, 1));
        assertFalse(BruteCharge.isCharging(true, 0));
        assertFalse(BruteCharge.isCharging(true, -1));
        assertFalse(BruteCharge.isCharging(false, 15));
    }

    @Test
    void onlyAChargeShortensTheSmoothing() {
        assertEquals(3, BruteCharge.lerpSteps(false, 3));
        assertEquals(1, BruteCharge.lerpSteps(true, 3));
        assertEquals(0, BruteCharge.lerpSteps(true, 0));
    }
}
