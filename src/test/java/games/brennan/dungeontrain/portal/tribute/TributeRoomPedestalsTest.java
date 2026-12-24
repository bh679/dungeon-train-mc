package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.portal.tribute.TributeRoomStore.Landed;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void theRoomIsWrittenOnlyAfterThePlayerIsSavedWithoutTheItem() {
        List<String> steps = new ArrayList<>();
        assertTrue(TributeRoomPedestals.put(() -> steps.add("player"), () -> { steps.add("room"); return Landed.YES; }));
        assertEquals(List.of("player", "room"), steps);

        steps.clear();
        assertFalse(TributeRoomPedestals.put(() -> false, () -> { steps.add("room"); return Landed.YES; }));
        assertTrue(steps.isEmpty(), "a player still saved holding it means the room never gets it");
    }

    @Test
    void aPutIsUndoneOnlyWhenTheRoomSurelyNeverGotIt() {
        assertFalse(TributeRoomPedestals.put(() -> true, () -> Landed.NO));
        assertTrue(TributeRoomPedestals.put(() -> true, () -> Landed.UNKNOWN), "it may still land: giving it back would copy it");
    }

    @Test
    void aTakeNeedsTheRoomSurelyWithoutIt() {
        assertTrue(TributeRoomPedestals.take(() -> Landed.YES));
        assertFalse(TributeRoomPedestals.take(() -> Landed.NO));
        assertFalse(TributeRoomPedestals.take(() -> Landed.UNKNOWN));
    }
}
