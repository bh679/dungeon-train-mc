package games.brennan.dungeontrain.advancement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GiftRoomRangeTest {

    @Test
    void sameRoomCounts() {
        assertTrue(GiftRoomRange.withinOneRoom(5, 5));
    }

    @Test
    void nextRoomEitherSideCounts() {
        assertTrue(GiftRoomRange.withinOneRoom(5, 4));
        assertTrue(GiftRoomRange.withinOneRoom(5, 6));
    }

    @Test
    void twoRoomsAwayDoesNotCount() {
        assertFalse(GiftRoomRange.withinOneRoom(5, 7));
        assertFalse(GiftRoomRange.withinOneRoom(5, 3));
    }

    @Test
    void offTrainNeverCounts() {
        assertFalse(GiftRoomRange.withinOneRoom(null, 5));
        assertFalse(GiftRoomRange.withinOneRoom(5, null));
        assertFalse(GiftRoomRange.withinOneRoom(null, null));
    }

    @Test
    void extremeIndicesDoNotOverflow() {
        assertFalse(GiftRoomRange.withinOneRoom(Integer.MAX_VALUE, Integer.MIN_VALUE));
    }
}
