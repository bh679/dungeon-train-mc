package games.brennan.dungeontrain.client.render;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarriageTextureScanPlanTest {

    @Test
    @DisplayName("the first tick scans, then once every interval")
    void scansOnSchedule() {
        assertTrue(CarriageTextureScanPlan.scanDue(1, -1));
        assertFalse(CarriageTextureScanPlan.scanDue(2, 1));
        assertFalse(CarriageTextureScanPlan.scanDue(40, 1));
        assertTrue(CarriageTextureScanPlan.scanDue(41, 1));
    }

    @Test
    @DisplayName("a tick counter that went backwards scans again")
    void scansAfterCounterReset() {
        assertTrue(CarriageTextureScanPlan.scanDue(3, 900));
    }

    @Test
    @DisplayName("box volume counts both ends and is 0 for an inverted box")
    void volumeOfBox() {
        assertEquals(1L, CarriageTextureScanPlan.volume(5, 5, 5, 5, 5, 5));
        assertEquals(9L * 7 * 5, CarriageTextureScanPlan.volume(0, 0, 0, 8, 6, 4));
        assertEquals(0L, CarriageTextureScanPlan.volume(0, 0, 0, -1, 6, 4));
    }

    @Test
    @DisplayName("a carriage is read only while the block budget lasts")
    void budget() {
        assertTrue(CarriageTextureScanPlan.fits(0, 500));
        assertTrue(CarriageTextureScanPlan.fits(CarriageTextureScanPlan.BLOCK_BUDGET - 500, 500));
        assertFalse(CarriageTextureScanPlan.fits(CarriageTextureScanPlan.BLOCK_BUDGET - 499, 500));
        assertFalse(CarriageTextureScanPlan.fits(0, 0));
    }
}
