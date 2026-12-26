package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeRoomEdgeNoticeTest {

    @Test
    void showsAtMostOnceEveryTwoMinutes() {
        assertTrue(TributeRoomEdgeNotice.due(null, 5L), "the first block past the edge");
        assertFalse(TributeRoomEdgeNotice.due(1_000L, 1_000L));
        assertFalse(TributeRoomEdgeNotice.due(1_000L, 120_999L));
        assertTrue(TributeRoomEdgeNotice.due(1_000L, 121_000L));
    }
}
