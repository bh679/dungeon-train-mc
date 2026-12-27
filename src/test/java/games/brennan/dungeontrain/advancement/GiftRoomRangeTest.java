package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.train.CarriageSpan;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two groups of 3: A holds carriages 10-12, B holds 13-15, flatbeds between 12 and 13. */
class GiftRoomRangeTest {

    private static CarriageSpan inA(int rawPIdx) { return CarriageSpan.of(rawPIdx, 10, 3); }
    private static CarriageSpan inB(int rawPIdx) { return CarriageSpan.of(rawPIdx, 13, 3); }
    private static final CarriageSpan A_BACK_FLATBED = inA(13);
    private static final CarriageSpan B_FRONT_FLATBED = inB(12);

    @Test
    void sameAndNextCarriageCount() {
        assertTrue(GiftRoomRange.withinOneRoom(inA(11), inA(11)));
        assertTrue(GiftRoomRange.withinOneRoom(inA(11), inA(12)));
        assertTrue(GiftRoomRange.withinOneRoom(inA(11), inA(10)));
    }

    @Test
    void twoCarriagesAwayDoesNotCount() {
        assertFalse(GiftRoomRange.withinOneRoom(inA(10), inA(12)));
    }

    @Test
    void flatbedsAreNotARoomOfTheirOwn() {
        // Last carriage of A to first carriage of B, across both flatbeds: next room.
        assertTrue(GiftRoomRange.withinOneRoom(inA(12), inB(13)));
        assertFalse(GiftRoomRange.withinOneRoom(inA(12), inB(14)));
    }

    @Test
    void standingOnFlatbedsJoinsBothNeighbours() {
        for (CarriageSpan flatbed : new CarriageSpan[] {A_BACK_FLATBED, B_FRONT_FLATBED}) {
            assertTrue(GiftRoomRange.withinOneRoom(flatbed, inA(11)));
            assertTrue(GiftRoomRange.withinOneRoom(flatbed, inA(12)));
            assertTrue(GiftRoomRange.withinOneRoom(flatbed, inB(13)));
            assertTrue(GiftRoomRange.withinOneRoom(flatbed, inB(14)));
            assertFalse(GiftRoomRange.withinOneRoom(flatbed, inA(10)));
            assertFalse(GiftRoomRange.withinOneRoom(flatbed, inB(15)));
        }
        assertTrue(GiftRoomRange.withinOneRoom(A_BACK_FLATBED, B_FRONT_FLATBED));
    }

    @Test
    void offTrainNeverCounts() {
        assertFalse(GiftRoomRange.withinOneRoom(null, inA(11)));
        assertFalse(GiftRoomRange.withinOneRoom(inA(11), null));
        assertFalse(GiftRoomRange.withinOneRoom(null, null));
    }

    @Test
    void extremeIndicesDoNotOverflow() {
        assertFalse(GiftRoomRange.withinOneRoom(
            new CarriageSpan(Integer.MAX_VALUE, Integer.MAX_VALUE),
            new CarriageSpan(Integer.MIN_VALUE, Integer.MIN_VALUE)));
    }
}
