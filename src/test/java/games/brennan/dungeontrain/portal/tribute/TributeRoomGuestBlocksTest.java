package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomGuestBlocksTest {

    @Test
    void aBlockStandsTenSeconds() {
        assertEquals(200, TributeRoomGuestBlocks.SELF_MINE_TICKS);
        assertFalse(TributeRoomGuestBlocks.due(1000, 1000));
        assertFalse(TributeRoomGuestBlocks.due(1000, 1199));
        assertTrue(TributeRoomGuestBlocks.due(1000, 1200));
        assertTrue(TributeRoomGuestBlocks.due(1000, 5000), "a late tick still mines it");
    }

    @Test
    void theCrackDeepensFromPlacingToTheEnd() {
        assertEquals(0, TributeRoomGuestBlocks.crackStage(0));
        assertEquals(0, TributeRoomGuestBlocks.crackStage(19));
        assertEquals(1, TributeRoomGuestBlocks.crackStage(20));
        assertEquals(5, TributeRoomGuestBlocks.crackStage(100));
        assertEquals(9, TributeRoomGuestBlocks.crackStage(199));
        assertEquals(9, TributeRoomGuestBlocks.crackStage(400), "never past the last stage");
        assertEquals(0, TributeRoomGuestBlocks.crackStage(-5));
    }
}
