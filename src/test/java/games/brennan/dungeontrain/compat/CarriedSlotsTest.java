package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarriedSlotsTest {

    @Test
    void backpackSlotsFollowTheInventory() {
        assertEquals(41, CarriedSlots.ofBackpack(0));
        assertEquals(148, CarriedSlots.ofBackpack(107));
        assertEquals(149, CarriedSlots.COUNT);
    }

    @Test
    void lockedAndUnknownSlotsAreNotUsable() {
        assertTrue(CarriedSlots.usable(0, 0));
        assertTrue(CarriedSlots.usable(40, 0));
        assertFalse(CarriedSlots.usable(41, 0));
        assertTrue(CarriedSlots.usable(41, 1));
        assertFalse(CarriedSlots.usable(42, 1));
        assertTrue(CarriedSlots.usable(148, 108));
        assertFalse(CarriedSlots.usable(149, 108));
        assertFalse(CarriedSlots.usable(149, 500));
        assertFalse(CarriedSlots.usable(-1, 108));
        assertFalse(CarriedSlots.usable(41, -5));
    }
}
