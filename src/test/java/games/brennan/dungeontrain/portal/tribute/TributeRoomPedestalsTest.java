package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeRoomPedestalsTest {

    @Test
    void ownerPutsAnItemOnAnEmptyPedestal() {
        assertTrue(TributeRoomPedestals.useAllowed(true, true, true, false, false));
        assertFalse(TributeRoomPedestals.useAllowed(true, true, false, false, true), "nothing in hand, nothing to do");
    }

    @Test
    void applesNeverGoOn() {
        assertFalse(TributeRoomPedestals.useAllowed(true, true, true, true, false));
        assertFalse(TributeRoomPedestals.useAllowed(true, true, true, true, true));
    }

    @Test
    void ownerTakesBackOnlyWhatTheyPutThereThisRun() {
        assertTrue(TributeRoomPedestals.useAllowed(true, false, false, false, true));
        assertTrue(TributeRoomPedestals.useAllowed(true, false, true, true, true), "an apple in hand does not stop a take");
        assertFalse(TributeRoomPedestals.useAllowed(true, false, false, false, false), "an earlier life's item stays");
    }

    @Test
    void nobodyElseUsesIt() {
        for (int bits = 0; bits < 16; bits++) {
            assertFalse(TributeRoomPedestals.useAllowed(false, (bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0));
        }
    }

    @Test
    void anEmptyPedestalIsSentWithItsItemKey() {
        assertTrue(TributeRoomPedestals.emptyTag().contains("active_item"), "without the key the client keeps the old item");
    }
}
