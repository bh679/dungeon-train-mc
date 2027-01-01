package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which rooms stand across the sunk band's edge (report E1KT12RK: a room at X 208388, sunk from 208428). */
class PortalEdgeRoomsTest {

    private static final int BEDROCK_Y = 32;
    private static final int LID_Y = 224;
    private static final IntPredicate SUNK = x -> x >= 208_428 && x < 210_000;

    private static boolean crosses(int minX, int maxX, int minY, int maxY) {
        return PortalEdgeRooms.crosses(minX, maxX, minY, maxY, BEDROCK_Y, LID_Y, SUNK);
    }

    @Test
    @DisplayName("a basement room that reaches the sea, or the chunk it spills into, crosses")
    void basementRoomAtTheEdge() {
        assertTrue(crosses(208_388, 208_450, -14, 10), "into the sea");
        assertTrue(crosses(208_388, 208_416, -14, 10), "into the spill");
        assertFalse(crosses(208_350, 208_415, -14, 10), "short of it: the stock floor hides it whole");
        assertTrue(crosses(208_440, 208_500, -14, 10), "laid wholly in the sea, ahead of the train");
    }

    @Test
    @DisplayName("a basement room past the far end crosses there too")
    void farEnd() {
        assertTrue(crosses(209_990, 210_050, -14, 10));
        assertFalse(crosses(210_040, 210_090, -14, 10));
    }

    @Test
    @DisplayName("a room over the lid crosses only where it runs out past it")
    void roomOverTheLid() {
        assertFalse(crosses(208_500, 208_560, LID_Y + 2, LID_Y + 20), "over the lid: the seal hides it whole");
        assertTrue(crosses(209_980, 210_040, LID_Y + 2, LID_Y + 20));
        assertTrue(crosses(208_410, 208_470, LID_Y + 2, LID_Y + 20));
        assertFalse(crosses(210_050, 210_100, LID_Y + 2, LID_Y + 20), "another band's attic");
    }

    @Test
    @DisplayName("nothing in the open world counts as a room")
    void openWorld() {
        assertFalse(crosses(208_400, 208_460, 60, 90));
    }
}
